#include "PeLoader.h"
#include <algorithm>
#include <cerrno>
#include <cstdint>
#include <cstring>
#include <functional>
#include <iomanip>
#include <new>
#include <sstream>
#include <string>
#include <utility>
#include <vector>
#include <unistd.h>
#include <sys/stat.h>

namespace {
constexpr std::size_t IMAGE_LIMIT = 384ULL * 1024 * 1024;
constexpr std::size_t FILE_LIMIT = 512ULL * 1024 * 1024;
constexpr std::size_t CHUNK_SIZE = 1024 * 1024;
constexpr unsigned MAX_SECTIONS = 96, MAX_DLLS = 4096;
constexpr unsigned MAX_FUNCTIONS = 65536, MAX_NAME = 4096;
constexpr uint32_t SECTION_EXECUTE = 0x20000000U;
constexpr uint64_t ORDINAL_FLAG = 0x8000000000000000ULL;
using Reader = std::function<bool(std::size_t, unsigned char*, std::size_t)>;

struct Section {
    std::string name;
    uint32_t rva = 0, rawOffset = 0, rawSize = 0;
    uint32_t virtualSize = 0, characteristics = 0;
};
struct ImportResult {
    bool ok = true, present = false;
    unsigned dllCount = 0, functionCount = 0;
    unsigned namedCount = 0, ordinalCount = 0, boundCount = 0;
    std::string error, details;
};

bool fits(uint64_t offset, uint64_t length, uint64_t total) {
    return offset <= total && length <= total - offset;
}
uint16_t u16(const unsigned char* p) {
    return uint16_t(p[0]) | (uint16_t(p[1]) << 8);
}
uint32_t u32(const unsigned char* p) {
    return uint32_t(p[0]) | (uint32_t(p[1]) << 8) |
           (uint32_t(p[2]) << 16) | (uint32_t(p[3]) << 24);
}
uint64_t u64(const unsigned char* p) {
    return uint64_t(u32(p)) | (uint64_t(u32(p+4)) << 32);
}
std::string fail(const std::string& message) {
    return "PES 2019 NATIVE\nTESTE DO CARREGADOR PE\n"
           "========================================\n"
           "Resultado: REPROVADO\nErro: " + message + "\nExecucao: NAO\n";
}
bool power2(uint32_t n) { return n && !(n & (n-1)); }
bool validAlignment(uint32_t f, uint32_t s) {
    if (!power2(f) || !power2(s)) return false;
    return s < 4096 ? f == s : f >= 512 && f <= 65536 && f <= s;
}
uint32_t span(const Section& s) { return std::max(s.rawSize, s.virtualSize); }
std::string sectionName(const unsigned char* p) {
    std::size_t n = 0;
    while (n < 8 && p[n]) ++n;
    return std::string(reinterpret_cast<const char*>(p), n);
}
bool mapped(uint64_t rva, uint64_t length, uint32_t headers,
            const std::vector<Section>& sections) {
    if (!length || !fits(rva, length, UINT64_MAX)) return false;
    const uint64_t end = rva + length;
    while (rva < end) {
        if (rva < headers) { rva = std::min<uint64_t>(end, headers); continue; }
        bool found = false;
        for (const auto& s : sections) {
            uint64_t stop = uint64_t(s.rva) + s.rawSize;
            if (rva >= s.rva && rva < stop) {
                rva = std::min(end, stop); found = true; break;
            }
        }
        if (!found) return false;
    }
    return true;
}
bool readChunks(const Reader& read, std::size_t offset,
                unsigned char* dest, std::size_t length) {
    if (!length) return true;
    if (!dest) return false;
    for (std::size_t done = 0; done < length;) {
        auto n = std::min(CHUNK_SIZE, length-done);
        if (!read(offset+done, dest+done, n)) return false;
        done += n;
    }
    return true;
}
bool verifyRaw(const Reader& read, const std::vector<unsigned char>& image,
               const Section& s) {
    if (!fits(s.rva, s.rawSize, image.size())) return false;
    if (!s.rawSize) return true;
    std::vector<unsigned char> buf(std::min<std::size_t>(s.rawSize, CHUNK_SIZE));
    for (std::size_t done = 0; done < s.rawSize;) {
        auto n = std::min(buf.size(), std::size_t(s.rawSize)-done);
        if (!read(std::size_t(s.rawOffset)+done, buf.data(), n) ||
            std::memcmp(buf.data(), image.data()+s.rva+done, n)) return false;
        done += n;
    }
    return true;
}
bool verifyZeros(const std::vector<unsigned char>& image, const Section& s) {
    if (s.virtualSize <= s.rawSize) return true;
    uint64_t start = uint64_t(s.rva)+s.rawSize;
    uint32_t n = s.virtualSize-s.rawSize;
    if (!fits(start, n, image.size())) return false;
    return std::all_of(image.begin()+start, image.begin()+start+n,
                       [](unsigned char c){ return c == 0; });
}
bool imageString(const std::vector<unsigned char>& image, uint64_t rva,
                 uint32_t headers, const std::vector<Section>& sections,
                 std::string& out) {
    out.clear();
    for (unsigned i = 0; i < MAX_NAME; ++i) {
        uint64_t pos = rva+i;
        if (!fits(pos, 1, image.size()) || !mapped(pos, 1, headers, sections)) return false;
        unsigned char c = image[std::size_t(pos)];
        if (!c) return !out.empty();
        if (c < 0x20 || c > 0x7e) return false;
        out.push_back(char(c));
    }
    return false;
}
ImportResult verifyImports(const std::vector<unsigned char>& image,
                           uint32_t rva, uint32_t size, uint32_t headers,
                           const std::vector<Section>& sections) {
    ImportResult out;
    auto error = [&](const char* msg) { out.ok = false; out.error = msg; return out; };
    if (!rva && !size) return out;
    out.present = true;
    if (!rva || !size || !fits(rva,size,image.size()) ||
        !mapped(rva,size,headers,sections)) return error("Diretorio de importacoes invalido.");
    uint64_t end = uint64_t(rva)+size;
    std::ostringstream details;
    bool terminated = false;
    for (uint64_t pos = rva; fits(pos,20,end); pos += 20) {
        const auto* p = image.data()+pos;
        uint32_t original = u32(p), stamp = u32(p+4), chain = u32(p+8);
        uint32_t name = u32(p+12), first = u32(p+16);
        if (!(original || stamp || chain || name || first)) { terminated = true; break; }
        if (++out.dllCount > MAX_DLLS) return error("Limite de DLLs excedido.");
        std::string dll;
        if (!name || !imageString(image,name,headers,sections,dll))
            return error("Nome de DLL invalido.");
        details << "\nDLL: " << dll << "\n";
        uint32_t thunk = original ? original : first;
        if (!thunk || !first) return error("Tabela de importacao sem thunk.");
        bool done = false;
        for (unsigned i = 0; i <= MAX_FUNCTIONS; ++i) {
            uint64_t at = uint64_t(thunk)+uint64_t(i)*8;
            if (!fits(at,8,image.size()) || !mapped(at,8,headers,sections))
                return error("Thunk fora dos dados mapeados.");
            uint64_t value = u64(image.data()+at);
            if (!value) { done = true; break; }
            if (++out.functionCount > MAX_FUNCTIONS) return error("Limite de funcoes excedido.");
            if (value & ORDINAL_FLAG) {
                uint16_t ordinal = uint16_t(value & 0xffff);
                if (!ordinal) return error("Ordinal invalido.");
                ++out.ordinalCount;
                details << "  Ordinal: " << ordinal << "\n";
                continue;
            }
            std::string function;
            bool valid = value <= UINT32_MAX && fits(value,3,image.size()) &&
                         mapped(value,3,headers,sections) &&
                         imageString(image,value+2,headers,sections,function);
            if (!valid) {
                if (original) return error("Nome de funcao importada invalido.");
                ++out.boundCount;
                details << "  Valor vinculado/nao identificado: 0x"
                        << std::hex << value << std::dec << "\n";
                continue;
            }
            ++out.namedCount;
            details << "  Funcao: " << function << "\n";
        }
        if (!done) return error("Tabela de thunks sem terminador.");
    }
    if (!terminated) return error("Descritores sem terminador.");
    out.details = details.str();
    return out;
}

std::string loadImage(const Reader& read, std::size_t size) {
    if (!read || size < 64 || size > FILE_LIMIT) return fail("Tamanho de arquivo invalido.");
    unsigned char dos[64] = {};
    if (!read(0,dos,64) || dos[0]!='M' || dos[1]!='Z') return fail("Cabecalho DOS invalido.");
    uint32_t pe = u32(dos+0x3c);
    if (!fits(pe,24,size)) return fail("Offset PE fora do arquivo.");
    unsigned char coff[24];
    if (!read(pe,coff,24) || std::memcmp(coff,"PE\0\0",4)) return fail("Assinatura PE invalida.");
    uint16_t machine = u16(coff+4), count = u16(coff+6);
    uint32_t timestamp = u32(coff+8);
    uint16_t optSize = u16(coff+20), characteristics = u16(coff+22);
    if (machine != 0x8664 || !count || count > MAX_SECTIONS) return fail("Machine ou numero de secoes invalido.");
    std::size_t opt = std::size_t(pe)+24;
    unsigned char o[112];
    if (optSize < 112 || !fits(opt,optSize,size) || !read(opt,o,112) || u16(o)!=0x20b)
        return fail("Optional Header PE32+ invalido.");
    uint32_t entry = u32(o+16), sa = u32(o+32), fa = u32(o+36);
    uint64_t base = u64(o+24);
    uint32_t imageSize = u32(o+56), headers = u32(o+60);
    uint32_t dirs = u32(o+108);
    if (!validAlignment(fa,sa)) return fail("Alinhamento invalido.");
    if (!imageSize || !headers || headers > imageSize || headers > size ||
        imageSize > IMAGE_LIMIT || imageSize % sa || headers % fa)
        return fail("Dimensoes da imagem invalidas.");
    if (dirs > 16 || dirs > (optSize-112)/8) return fail("Diretorios PE invalidos.");
    uint32_t importRva=0, importSize=0, relocRva=0, relocSize=0;
    struct Dir { uint32_t rva, size; };
    std::vector<Dir> directories;
    for (uint32_t i=0; i<dirs; ++i) {
        unsigned char d[8];
        if (!read(opt+112+i*8,d,8)) return fail("Falha ao ler diretorio.");
        uint32_t r=u32(d), n=u32(d+4);
        if ((!r) != (!n)) return fail("Diretorio PE incompleto.");
        if (r && !fits(r,n,i==4 ? size : imageSize)) return fail("Diretorio fora dos limites.");
        directories.push_back({r,n});
        if (i==1) { importRva=r; importSize=n; }
        if (i==5) { relocRva=r; relocSize=n; }
    }
    std::size_t table=opt+optSize;
    if (!fits(table,uint64_t(count)*40,headers) || !fits(table,uint64_t(count)*40,size))
        return fail("Tabela de secoes fora dos cabecalhos.");
    std::vector<Section> sections;
    sections.reserve(count);
    for (unsigned i=0; i<count; ++i) {
        unsigned char d[40];
        if (!read(table+i*40,d,40)) return fail("Falha ao ler secao.");
        Section s;
        s.name=sectionName(d); s.virtualSize=u32(d+8); s.rva=u32(d+12);
        s.rawSize=u32(d+16); s.rawOffset=u32(d+20); s.characteristics=u32(d+36);
        if (!span(s) || s.rva % sa || s.rva < headers || !fits(s.rva,span(s),imageSize))
            return fail("Secao virtual invalida: "+s.name);
        if (s.rawSize && (s.rawOffset < headers || s.rawOffset % fa || s.rawSize % fa ||
                           !fits(s.rawOffset,s.rawSize,size)))
            return fail("Dados brutos invalidos: "+s.name);
        for (const auto& p : sections) {
            if (uint64_t(s.rva)<uint64_t(p.rva)+span(p) &&
                uint64_t(p.rva)<uint64_t(s.rva)+span(s))
                return fail("Secoes virtuais sobrepostas.");
            if (s.rawSize && p.rawSize &&
                uint64_t(s.rawOffset)<uint64_t(p.rawOffset)+p.rawSize &&
                uint64_t(p.rawOffset)<uint64_t(s.rawOffset)+s.rawSize)
                return fail("Dados brutos sobrepostos.");
        }
        sections.push_back(std::move(s));
    }
    for (std::size_t i=0; i<directories.size(); ++i) {
        auto d=directories[i];
        if (i!=4 && d.rva && !mapped(d.rva,d.size,headers,sections))
            return fail("Diretorio nao pertence aos dados mapeados.");
    }
    std::string entrySection = "NENHUMA";
    if (entry) {
        if (entry >= imageSize) return fail("Entry Point fora da imagem.");
        for (const auto& s : sections) {
            if ((s.characteristics & SECTION_EXECUTE) && entry >= s.rva &&
                uint64_t(entry)<uint64_t(s.rva)+s.virtualSize) {
                entrySection=s.name; break;
            }
        }
        if (entrySection=="NENHUMA") return fail("Entry Point fora de secao executavel.");
    }
    std::vector<unsigned char> image(imageSize,0);
    if (!readChunks(read,0,image.data(),headers)) return fail("Falha ao copiar cabecalhos.");
    for (const auto& s : sections)
        if (s.rawSize && !readChunks(read,s.rawOffset,image.data()+s.rva,s.rawSize))
            return fail("Falha ao copiar secao: "+s.name);
    unsigned rawCount=0, zeroCount=0;
    for (const auto& s : sections) {
        if (!verifyRaw(read,image,s)) return fail("Integridade bruta falhou: "+s.name);
        if (!verifyZeros(image,s)) return fail("Zero-fill falhou: "+s.name);
        if (s.rawSize) ++rawCount;
        if (s.virtualSize>s.rawSize) ++zeroCount;
    }
    ImportResult imports=verifyImports(image,importRva,importSize,headers,sections);
    if (!imports.ok) return fail(imports.error);
    std::ostringstream r;
    r << "PES 2019 NATIVE\nTESTE DO CARREGADOR PE\n"
      << "========================================\n"
      << "Formato: PE32+ / AMD64\nMachine: 0x" << std::hex << machine << std::dec
      << "\nTimestamp: " << timestamp << "\nCharacteristics: 0x" << std::hex << characteristics
      << "\nImageBase: 0x" << base << "\nSectionAlignment: 0x" << sa
      << "\nFileAlignment: 0x" << fa << std::dec
      << "\nSizeOfImage: " << imageSize << " bytes\nSizeOfHeaders: " << headers
      << " bytes\nEntry RVA: 0x" << std::hex << entry << std::dec
      << "\nSecao de entrada: " << entrySection
      << "\nSubsystem: 0x" << std::hex << u16(o+68)
      << "\nDLL Characteristics: 0x" << u16(o+70)
      << "\nChecksum: 0x" << u32(o+64) << std::dec
      << "\nStack Reserve: " << u64(o+72) << " bytes\nStack Commit: " << u64(o+80)
      << " bytes\nHeap Reserve: " << u64(o+88) << " bytes\nHeap Commit: " << u64(o+96)
      << " bytes\nLoader Flags: 0x" << std::hex << u32(o+104) << std::dec
      << "\nDiretorios declarados: " << dirs
      << "\nSecoes validadas: " << sections.size()
      << "\nSecoes com dados copiados: " << rawCount
      << "\nSecoes com zero-fill: " << zeroCount
      << "\nIntegridade dos dados: APROVADA\nDiretorio de relocations: ";
    if (!relocRva || !relocSize) r << "AUSENTE\n";
    else r << "PRESENTE (RVA 0x" << std::hex << relocRva << ", tamanho 0x" << relocSize << std::dec << ")\n";
    r << "DLLs importadas: " << imports.dllCount
      << "\nFuncoes importadas: " << imports.functionCount
      << "\nImportacoes por nome: " << imports.namedCount
      << "\nImportacoes por ordinal: " << imports.ordinalCount
      << "\nImportacoes vinculadas/nao identificadas: " << imports.boundCount
      << "\nTabela de importacoes: APROVADA\n\nDEPENDENCIAS DECLARADAS\n"
      << "========================================\n";
    if (imports.present) r << imports.details;
    else r << "Nenhuma importacao declarada.\n";
    r << "\nCOMPATIBILIDADE\n========================================\n"
      << "Realocacoes de base: " << (relocRva && relocSize ? "PRESENTES" : "AUSENTES")
      << "\nAplicacao de realocacoes: NAO TESTADA\n"
      << "Resolucao de DLLs e funcoes: NAO TESTADA\n"
      << "Execucao x86-64 em ARM64: NAO TESTADA\n"
      << "Memoria temporaria: LIBERADA AO RETORNAR\nExecucao: NAO\n"
      << "========================================\nResultado: CABECALHOS E MAPEAMENTO APROVADOS\n";
    return r.str();
}
} // namespace

std::string testPeLoad(const unsigned char* file, std::size_t size) {
    if (!file || !size || size > FILE_LIMIT) return fail("Buffer de entrada invalido.");
    try {
        Reader read = [file,size](std::size_t off, unsigned char* dest, std::size_t n) {
            if (!fits(off,n,size) || (n && !dest)) return false;
            if (n) std::memcpy(dest,file+off,n);
            return true;
        };
        return loadImage(read,size);
    } catch (const std::bad_alloc&) { return fail("Memoria insuficiente."); }
      catch (...) { return fail("Erro inesperado durante a analise PE."); }
}

std::string testPeLoadFd(int fd) {
    struct stat st {};
    if (fd < 0 || fstat(fd,&st) != 0 || !S_ISREG(st.st_mode) || st.st_size <= 0 ||
        uint64_t(st.st_size) > FILE_LIMIT) return fail("Descritor ou tamanho de arquivo invalido.");
    auto size=std::size_t(st.st_size);
    try {
        Reader read = [fd,size](std::size_t off, unsigned char* dest, std::size_t n) {
            if (!fits(off,n,size) || (n && !dest)) return false;
            std::size_t done=0;
            while (done<n) {
                ssize_t got=pread(fd,dest+done,n-done,off_t(off+done));
                if (got<0 && errno==EINTR) continue;
                if (got<=0) return false;
                done+=std::size_t(got);
            }
            return true;
        };
        return loadImage(read,size);
    } catch (const std::bad_alloc&) { return fail("Memoria insuficiente."); }
      catch (...) { return fail("Erro inesperado durante a analise PE."); }
}
