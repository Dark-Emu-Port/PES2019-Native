#include <jni.h>
#include "X64CpuState.h"
#include <cstdint>
#include <vector>
#include <mutex>
#include <sstream>
#include <cstring>
#include <algorithm>
#include <unistd.h>
#include <sys/stat.h>
#include <cerrno>
#include <memory>
#include <stdexcept>
#include <string>

namespace {
using U = uint64_t;
struct Session {
    std::vector<unsigned char> image;
    pesx64::CpuState cpu{};
    U preferred = 0, guestBase = 0;
    U relocCount = 0, relocBlocks = 0;
    bool relocApplied = false;
    std::string relocInfo = "NAO APLICADAS";
};
std::mutex mu;
std::unique_ptr<Session> current;
U rd(const unsigned char* p, int n) {
    U v = 0;
    for (int i = 0; i < n; ++i) v |= U(p[i]) << (8*i);
    return v;
}
void wr64(unsigned char* p, U v) {
    for (int i = 0; i < 8; ++i) p[i] = static_cast<unsigned char>(v >> (8*i));
}
bool fits(U a, U n, U total) { return a <= total && n <= total-a; }
void require(bool ok, const char* msg = "PE invalido") {
    if (!ok) throw std::runtime_error(msg);
}
void readAt(int fd, U off, unsigned char* dst, U n, U size) {
    require(fits(off,n,size), "Leitura fora do arquivo");
    while (n) {
        size_t chunk = std::min<U>(n,1024*1024);
        ssize_t r = pread(fd,dst,chunk,static_cast<off_t>(off));
        if (r < 0 && errno == EINTR) continue;
        require(r > 0,"Falha de leitura");
        dst += r; off += r; n -= r;
    }
}
struct Sec { U r,v,raw,off,flags; };
bool mapped(U r, U n, U headers, const std::vector<Sec>& sections) {
    if (!n) return false;
    if (fits(r,n,headers)) return true;
    for (const auto& s : sections)
        if (r >= s.r && fits(r-s.r,n,std::max(s.v,s.raw))) return true;
    return false;
}
void relocate(Session& s, U rva, U size, U headers,
              const std::vector<Sec>& sections) {
    if (!rva && !size) {
        s.relocInfo = "AUSENTE (base preferida mantida)";
        s.guestBase = s.preferred;
        return;
    }
    require(rva && size && fits(rva,size,s.image.size()) &&
            mapped(rva,size,headers,sections),"Diretorio de relocacoes invalido");
    // Primeiro valida e coleta todos os alvos; so depois modifica a imagem.
    std::vector<U> targets;
    U pos = rva, end = rva+size;
    while (pos < end) {
        require(fits(pos,8,end),"Cabecalho de bloco truncado");
        const auto* p = s.image.data()+pos;
        U page = rd(p,4), block = rd(p+4,4);
        require((page & 0xfff) == 0 && page < s.image.size() &&
                block >= 8 && (block % 2) == 0 && fits(pos,block,end),
                "Bloco de relocacoes invalido");
        ++s.relocBlocks;
        for (U i = 8; i < block; i += 2) {
            U item = rd(s.image.data()+pos+i,2);
            U type = item >> 12;
            if (type == 0) continue; // IMAGE_REL_BASED_ABSOLUTE: padding
            require(type == 10,"Tipo de relocacao nao suportado");
            U target = page+(item & 0xfff);
            require(fits(target,8,s.image.size()) &&
                    mapped(target,8,headers,sections),"Alvo DIR64 invalido");
            require(target+8 <= rva || target >= end,"Alvo dentro da tabela de relocacoes");
            targets.push_back(target);
        }
        pos += block;
    }
    std::sort(targets.begin(),targets.end());
    for (size_t i = 1; i < targets.size(); ++i)
        require(targets[i] >= targets[i-1]+8,"Relocacoes sobrepostas");
    U delta = s.guestBase-s.preferred; // aritmetica modulo 2^64
    for (U target : targets) {
        auto* p = s.image.data()+target;
        wr64(p,rd(p,8)+delta);
    }
    s.relocCount = targets.size();
    s.relocApplied = true;
    s.relocInfo = "APLICADAS";
}
std::string report(const Session& s) {
    std::ostringstream o;
    o << "PES 2019 NATIVE\nSESSAO PE EM MEMORIA\n"
      << "Imagem: " << s.image.size() << " bytes\nBase local: 0x" << std::hex
      << reinterpret_cast<uintptr_t>(s.image.data())
      << "\nImageBase preferida: 0x" << s.preferred
      << "\nBase virtual convidada: 0x" << s.guestBase
      << "\nRIP virtual convidado: 0x" << s.cpu.rip
      << "\nDelta virtual: 0x" << (s.guestBase-s.preferred)
      << std::dec << "\nRelocacoes: " << s.relocInfo
      << "\nBlocos: " << s.relocBlocks
      << "\nEntradas DIR64: " << s.relocCount
      << "\nImports: NAO RESOLVIDOS\nExecucao: NAO\n";
    return o.str();
}
std::unique_ptr<Session> load(int fd) {
    struct stat st{};
    require(fd >= 0 && fstat(fd,&st)==0 && S_ISREG(st.st_mode) &&
            st.st_size >= 64 && U(st.st_size)<=512ULL*1024*1024,
            "Descritor ou tamanho invalido");
    U size = st.st_size;
    unsigned char dos[64], coff[24], opt[112];
    readAt(fd,0,dos,64,size);
    require(dos[0]=='M' && dos[1]=='Z');
    U pe = rd(dos+60,4);
    readAt(fd,pe,coff,24,size);
    require(!std::memcmp(coff,"PE\0\0",4) && rd(coff+4,2)==0x8664);
    U count=rd(coff+6,2), os=rd(coff+20,2), op=pe+24;
    require(count && count<=96 && os>=112 && fits(op,os,size));
    readAt(fd,op,opt,112,size);
    require(rd(opt,2)==0x20b);
    U entry=rd(opt+16,4), base=rd(opt+24,8), sz=rd(opt+56,4), headers=rd(opt+60,4);
    U dirs=rd(opt+108,4);
    require(dirs<=16 && dirs<=(os-112)/8,"Diretorios invalidos");
    require(sz && sz<=384ULL*1024*1024 && headers && headers<=sz &&
            headers<=size && entry<sz && base<=UINT64_MAX-sz);
    U relocRva=0, relocSize=0;
    if (dirs>5) {
        unsigned char d[8];
        readAt(fd,op+112+5*8,d,8,size);
        relocRva=rd(d,4); relocSize=rd(d+4,4);
    }
    U table=op+os;
    require(fits(table,count*40,headers));
    std::vector<Sec> sections;
    bool executable=false;
    for (U i=0;i<count;++i) {
        unsigned char b[40];
        readAt(fd,table+i*40,b,40,size);
        Sec s{rd(b+12,4),rd(b+8,4),rd(b+16,4),rd(b+20,4),rd(b+36,4)};
        U n=std::max(s.v,s.raw);
        require(n && s.r>=headers && fits(s.r,n,sz));
        if (s.raw) require(s.off>=headers && fits(s.off,s.raw,size));
        for (const auto& p:sections)
            require(s.r>=p.r+std::max(p.v,p.raw) || p.r>=s.r+n);
        if (entry>=s.r && entry-s.r<s.v && (s.flags&0x20000000)) executable=true;
        sections.push_back(s);
    }
    require(entry && executable,"Entrada invalida");
    auto s=std::make_unique<Session>();
    s->image.resize(sz);
    readAt(fd,0,s->image.data(),headers,size);
    for (const auto& p:sections)
        if (p.raw) readAt(fd,p.off,s->image.data()+p.r,p.raw,size);
    s->preferred=base;
    // Base convidada de teste, independente do ponteiro local Android.
    constexpr U shift=0x10000000ULL;
    require(base<=UINT64_MAX-shift-sz,"Base virtual invalida");
    s->guestBase=base+shift;
    relocate(*s,relocRva,relocSize,headers,sections);
    s->cpu.rip=s->guestBase+entry;
    return s;
}
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_PeSession_nativeOpen(JNIEnv* e,jobject,jint fd) {
    try {
        auto s=load(fd);
        auto msg=report(*s);
        std::lock_guard<std::mutex> l(mu);
        current=std::move(s);
        return e->NewStringUTF(msg.c_str());
    } catch (const std::exception& ex) {
        std::string msg=std::string("ERRO: ")+ex.what()+". Sessao anterior preservada.";
        return e->NewStringUTF(msg.c_str());
    } catch (...) {
        return e->NewStringUTF("ERRO: falha ao carregar. Sessao anterior preservada.");
    }
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_PeSession_nativeStatus(JNIEnv* e,jobject) {
    try {
        std::lock_guard<std::mutex> l(mu);
        auto s=current ? report(*current) : "Nenhuma sessao ativa.";
        return e->NewStringUTF(s.c_str());
    } catch (...) { return e->NewStringUTF("Erro ao consultar sessao."); }
}
extern "C" JNIEXPORT void JNICALL
Java_com_pesnative_PeSession_nativeClose(JNIEnv*,jobject) {
    std::lock_guard<std::mutex> l(mu);
    current.reset();
}
