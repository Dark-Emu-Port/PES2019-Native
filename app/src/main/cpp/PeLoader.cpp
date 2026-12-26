
#include "PeLoader.h"

#include <cstdint>
#include <cstring>
#include <memory>
#include <new>
#include <sstream>
#include <vector>
#include <functional>
#include <algorithm>
#include <cerrno>
#include <string>
#include <utility>

#include <unistd.h>
#include <sys/stat.h>

// ======================================================
// LIMITES DE SEGURANCA
// ======================================================

namespace {

constexpr std::size_t IMAGE_LIMIT =
        384ULL * 1024ULL * 1024ULL;

constexpr std::size_t FILE_LIMIT =
        512ULL * 1024ULL * 1024ULL;

constexpr std::size_t CHUNK_SIZE =
        1024ULL * 1024ULL;

constexpr uint32_t SECTION_EXECUTE =
        0x20000000U;

constexpr uint64_t ORDINAL_FLAG =
        0x8000000000000000ULL;

constexpr unsigned MAX_IMPORT_DLLS = 4096;
constexpr unsigned MAX_IMPORT_FUNCTIONS = 65536;
constexpr unsigned MAX_IMPORT_NAME = 4096;
constexpr unsigned MAX_SECTIONS = 96;

// ======================================================
// ESTRUTURAS
// ======================================================

struct Section {
    std::string name;

    uint32_t rva = 0;
    uint32_t rawOffset = 0;
    uint32_t rawSize = 0;
    uint32_t virtualSize = 0;
    uint32_t characteristics = 0;
};

struct ImportResult {
    bool ok = true;
    bool present = false;

    unsigned dllCount = 0;
    unsigned functionCount = 0;
    unsigned namedCount = 0;
    unsigned ordinalCount = 0;
    unsigned boundCount = 0;

    std::string error;
    std::string details;
};

using Reader = std::function<bool(
        std::size_t,
        unsigned char*,
        std::size_t
)>;

// ======================================================
// FUNCOES BASICAS
// ======================================================

bool fits(
        uint64_t offset,
        uint64_t length,
        uint64_t total
) {
    return offset <= total &&
           length <= total - offset;
}

uint16_t u16(const unsigned char* p) {
    return static_cast<uint16_t>(
            p[0] |
            (static_cast<uint16_t>(p[1]) << 8)
    );
}

uint32_t u32(const unsigned char* p) {
    return
            static_cast<uint32_t>(p[0]) |
            (static_cast<uint32_t>(p[1]) << 8) |
            (static_cast<uint32_t>(p[2]) << 16) |
            (static_cast<uint32_t>(p[3]) << 24);
}

uint64_t u64(const unsigned char* p) {
    return
            static_cast<uint64_t>(u32(p)) |
            (static_cast<uint64_t>(u32(p + 4)) << 32);
}

std::string fail(const std::string& message) {
    std::ostringstream out;

    out << "PES 2019 NATIVE\n";
    out << "TESTE DO CARREGADOR PE\n";
    out << "========================================\n";
    out << "Resultado: REPROVADO\n";
    out << "Erro: " << message << "\n";
    out << "Execucao: NAO\n";

    return out.str();
}

bool isPowerOfTwo(uint32_t value) {
    return value != 0 &&
           (value & (value - 1)) == 0;
}

bool validFileAlignment(
        uint32_t fileAlignment,
        uint32_t sectionAlignment
) {
    if (!isPowerOfTwo(fileAlignment) ||
        !isPowerOfTwo(sectionAlignment)) {
        return false;
    }

    if (sectionAlignment < 4096) {
        return fileAlignment == sectionAlignment;
    }

    return fileAlignment >= 512 &&
           fileAlignment <= 65536 &&
           fileAlignment <= sectionAlignment;
}

uint32_t sectionSpan(const Section& section) {
    return std::max(
            section.rawSize,
            section.virtualSize
    );
}

std::string sectionName(const unsigned char* p) {
    char name[9] = {};

    std::memcpy(name, p, 8);

    return std::string(name);
}

// ======================================================
// VERIFICACAO DE REGIOES MAPEADAS
// ======================================================

// Verifica se todo o intervalo possui dados provenientes
// dos cabecalhos ou de dados brutos das secoes.
//
// Permite intervalos que atravessem regioes contiguas,
// desde que nao existam lacunas sem dados mapeados.

bool isRangeMapped(
        uint64_t rva,
        uint64_t length,
        uint32_t headers,
        const std::vector<Section>& sections
) {
    if (length == 0) {
        return false;
    }

    uint64_t end = rva + length;

    if (end < rva) {
        return false;
    }

    uint64_t cursor = rva;

    while (cursor < end) {

        // Cabecalhos PE.
        if (cursor < headers) {
            cursor = std::min<uint64_t>(
                    end,
                    headers
            );

            continue;
        }

        bool found = false;

        for (const Section& section : sections) {

            if (section.rawSize == 0) {
                continue;
            }

            const uint64_t start =
                    section.rva;

            const uint64_t sectionEnd =
                    start + section.rawSize;

            if (cursor >= start &&
                cursor < sectionEnd) {

                cursor = std::min(
                        end,
                        sectionEnd
                );

                found = true;
                break;
            }
        }

        if (!found) {
            return false;
        }
    }

    return true;
}

// Verifica se o Entry Point pertence a uma secao
// com tamanho virtual e permissao de execucao.

bool isExecutableEntry(
        uint32_t entry,
        const std::vector<Section>& sections
) {
    for (const Section& section : sections) {

        if (section.virtualSize == 0) {
            continue;
        }

        if ((section.characteristics &
             SECTION_EXECUTE) == 0) {
            continue;
        }

        const uint64_t start =
                section.rva;

        const uint64_t end =
                start + section.virtualSize;

        if (entry >= start &&
            static_cast<uint64_t>(entry) < end) {
            return true;
        }
    }

    return false;
}

// ======================================================
// LEITURA EM BLOCOS
// ======================================================

bool readChunks(
        const Reader& read,
        std::size_t offset,
        unsigned char* destination,
        std::size_t length
) {
    if (length == 0) {
        return true;
    }

    if (destination == nullptr) {
        return false;
    }

    std::vector<unsigned char> buffer;

    try {
        buffer.resize(
                std::min(length, CHUNK_SIZE)
        );
    } catch (...) {
        return false;
    }

    std::size_t processed = 0;

    while (processed < length) {

        const std::size_t amount =
                std::min(
                        buffer.size(),
                        length - processed
                );

        if (!read(
                offset + processed,
                buffer.data(),
                amount
        )) {
            return false;
        }

        std::memcpy(
                destination + processed,
                buffer.data(),
                amount
        );

        processed += amount;
    }

    return true;
}

// ======================================================
// VALIDACAO DOS DADOS BRUTOS
// ======================================================

bool verifyRawData(
        const Reader& read,
        const std::vector<unsigned char>& image,
        const Section& section
) {
    if (section.rawSize == 0) {
        return true;
    }

    if (!fits(
            section.rawOffset,
            section.rawSize,
            FILE_LIMIT
    )) {
        return false;
    }

    if (!fits(
            section.rva,
            section.rawSize,
            image.size()
    )) {
        return false;
    }

    std::vector<unsigned char> buffer;

    try {
        buffer.resize(
                std::min<std::size_t>(
                        section.rawSize,
                        CHUNK_SIZE
                )
        );
    } catch (...) {
        return false;
    }

    std::size_t processed = 0;

    while (processed < section.rawSize) {

        const std::size_t amount =
                std::min(
                        buffer.size(),
                        section.rawSize - processed
                );

        if (!read(
                static_cast<std::size_t>(
                        section.rawOffset + processed
                ),
                buffer.data(),
                amount
        )) {
            return false;
        }

        if (std::memcmp(
                buffer.data(),
                image.data() + section.rva + processed,
                amount
        ) != 0) {
            return false;
        }

        processed += amount;
    }

    return true;
}

// ======================================================
// VALIDACAO DE ZERO-FILL
// ======================================================

bool verifyZeroFill(
        const std::vector<unsigned char>& image,
        const Section& section
) {
    if (section.virtualSize <= section.rawSize) {
        return true;
    }

    const uint32_t extra =
            section.virtualSize - section.rawSize;

    const uint64_t start =
            static_cast<uint64_t>(section.rva) +
            section.rawSize;

    if (!fits(start, extra, image.size())) {
        return false;
    }

    for (uint32_t i = 0; i < extra; ++i) {
        if (image[
                static_cast<std::size_t>(start + i)
        ] != 0) {
            return false;
        }
    }

    return true;
}

// ======================================================
// LEITURA DE STRING NA IMAGEM
// ======================================================

bool readImageString(
        const std::vector<unsigned char>& image,
        uint32_t rva,
        uint32_t headers,
        const std::vector<Section>& sections,
        std::string& result
) {
    result.clear();

    if (rva >= image.size()) {
        return false;
    }

    const std::size_t maximum =
            std::min<std::size_t>(
                    MAX_IMPORT_NAME,
                    image.size() - rva
            );

    for (std::size_t i = 0; i < maximum; ++i) {

        const uint64_t current =
                static_cast<uint64_t>(rva) + i;

        if (!isRangeMapped(
                current,
                1,
                headers,
                sections
        )) {
            return false;
        }

        const unsigned char c =
                image[static_cast<std::size_t>(current)];

        if (c == 0) {
            return !result.empty();
        }

        if (c < 0x20 || c > 0x7E) {
            return false;
        }

        result.push_back(
                static_cast<char>(c)
        );
    }

    return false;
}

// ======================================================
// VALIDACAO DAS IMPORTACOES
// ======================================================

ImportResult verifyImports(
        const std::vector<unsigned char>& image,
        uint32_t importRva,
        uint32_t importSize,
        uint32_t headers,
        const std::vector<Section>& sections
) {
    ImportResult result;

    if (importRva == 0 && importSize == 0) {
        result.present = false;
        result.details =
                "Diretorio de importacoes ausente.";
        return result;
    }

    if (importRva == 0 || importSize == 0) {
        result.ok = false;
        result.error =
                "Diretorio de importacoes incompleto.";
        return result;
    }

    result.present = true;

    if (!fits(
            importRva,
            importSize,
            image.size()
    )) {
        result.ok = false;
        result.error =
                "Diretorio de importacoes fora da imagem.";
        return result;
    }

    if (!isRangeMapped(
            importRva,
            importSize,
            headers,
            sections
    )) {
        result.ok = false;
        result.error =
                "Diretorio de importacoes nao possui dados mapeados.";
        return result;
    }

    const uint64_t directoryEnd =
            static_cast<uint64_t>(importRva) +
            importSize;

    uint64_t descriptorOffset = importRva;

    bool terminated = false;

    std::ostringstream details;

    while (descriptorOffset + 20 <= directoryEnd) {

        const unsigned char* descriptor =
                image.data() + descriptorOffset;

        const uint32_t originalThunk =
                u32(descriptor);

        const uint32_t timestamp =
                u32(descriptor + 4);

        const uint32_t forwarderChain =
                u32(descriptor + 8);

        const uint32_t nameRva =
                u32(descriptor + 12);

        const uint32_t firstThunk =
                u32(descriptor + 16);

        if (originalThunk == 0 &&
            timestamp == 0 &&
            forwarderChain == 0 &&
            nameRva == 0 &&
            firstThunk == 0) {

            terminated = true;
            break;
        }

        if (++result.dllCount > MAX_IMPORT_DLLS) {
            result.ok = false;
            result.error =
                    "Limite de DLLs importadas excedido.";
            return result;
        }

        std::string dllName;

        if (!readImageString(
                image,
                nameRva,
                headers,
                sections,
                dllName
        )) {
            result.ok = false;
            result.error =
                    "Nome de DLL importada invalido.";
            return result;
        }

        details << "\nDLL: " << dllName;

        // OriginalFirstThunk pode ser zero.
        // Nesse caso usamos FirstThunk.
        const uint32_t thunkRva =
                originalThunk != 0
                ? originalThunk
                : firstThunk;

        if (thunkRva == 0) {
            result.ok = false;
            result.error =
                    "Tabela de importacao sem Thunk.";
            return result;
        }

        const bool originalThunkPresent =
                originalThunk != 0;

        bool thunkTerminated = false;

        for (unsigned index = 0;
             index < MAX_IMPORT_FUNCTIONS;
             ++index) {

            const uint64_t current =
                    static_cast<uint64_t>(thunkRva) +
                    static_cast<uint64_t>(index) * 8;

            if (!fits(current, 8, image.size()) ||
                !isRangeMapped(
                        current,
                        8,
                        headers,
                        sections
                )) {
                result.ok = false;
                result.error =
                        "Thunk de importacao fora dos dados mapeados.";
                return result;
            }

            const uint64_t value =
                    u64(image.data() + current);

            if (value == 0) {
                thunkTerminated = true;
                break;
            }

            if (++result.functionCount >
                MAX_IMPORT_FUNCTIONS) {

                result.ok = false;
                result.error =
                        "Limite de funcoes importadas excedido.";
                return result;
            }

            if ((value & ORDINAL_FLAG) != 0) {

                const uint16_t ordinal =
                        static_cast<uint16_t>(
                                value & 0xFFFF
                        );

                if (ordinal == 0) {
                    result.ok = false;
                    result.error =
                            "Ordinal de importacao invalido.";
                    return result;
                }

                ++result.ordinalCount;

                details << "\n  Ordinal: "
                        << ordinal;

                continue;
            }

            // Quando OriginalFirstThunk existe,
            // os valores devem ser RVAs de nomes
            // ou ordinais.
            //
            // Quando OriginalFirstThunk e zero,
            // FirstThunk pode conter enderecos ja
            // vinculados pelo mecanismo de bound imports.

            if (value > UINT32_MAX) {

                if (!originalThunkPresent) {
                    ++result.boundCount;

                    details << "\n  Importacao vinculada";
                    continue;
                }

                result.ok = false;
                result.error =
                        "RVA de funcao importada invalido.";
                return result;
            }

            const uint32_t nameEntry =
                    static_cast<uint32_t>(value);

            if (!fits(nameEntry, 3, image.size()) ||
                !isRangeMapped(
                        nameEntry,
                        3,
                        headers,
                        sections
                )) {

                if (!originalThunkPresent) {
                    ++result.boundCount;

                    details << "\n  Importacao vinculada";
                    continue;
                }

                result.ok = false;
                result.error =
                        "IMAGE_IMPORT_BY_NAME invalido.";
                return result;
            }

            std::string functionName;

            if (!readImageString(
                    image,
                    nameEntry + 2,
                    headers,
                    sections,
                    functionName
            )) {

                if (!originalThunkPresent) {
                    ++result.boundCount;

                    details << "\n  Importacao vinculada";
                    continue;
                }

                result.ok = false;
                result.error =
                        "Nome de funcao importada invalido.";
                return result;
            }

            ++result.namedCount;

            details << "\n  Funcao: "
                    << functionName;
        }

        if (!thunkTerminated) {
            result.ok = false;
            result.error =
                    "Tabela de Thunks sem terminador.";
            return result;
        }

        descriptorOffset += 20;
    }

    if (!terminated) {
        result.ok = false;
        result.error =
                "Descritores de importacao sem terminador.";
        return result;
    }

    result.details = details.str();

    return result;
}

// ======================================================
// CARREGAMENTO E ANALISE DA IMAGEM PE
// ======================================================

std::string loadImage(
        const Reader& read,
        std::size_t size
) {
    if (!read || size < 64) {
        return fail("Arquivo PE muito pequeno.");
    }

    if (size > FILE_LIMIT) {
        return fail(
                "Arquivo acima do limite de 512 MiB."
        );
    }

    // --------------------------------------------------
    // CABECALHO DOS
    // --------------------------------------------------

    unsigned char dos[64] = {};

    if (!read(0, dos, sizeof(dos))) {
        return fail("Falha ao ler cabecalho DOS.");
    }

    if (dos[0] != 'M' || dos[1] != 'Z') {
        return fail("Assinatura MZ invalida.");
    }

    const uint32_t peOffset =
            u32(dos + 0x3C);

    if (!fits(peOffset, 24, size)) {
        return fail("Offset PE fora do arquivo.");
    }

    // --------------------------------------------------
    // ASSINATURA PE
    // --------------------------------------------------

    unsigned char signature[4];

    if (!read(
            peOffset,
            signature,
            sizeof(signature)
    )) {
        return fail("Falha ao ler assinatura PE.");
    }

    if (signature[0] != 'P' ||
        signature[1] != 'E' ||
        signature[2] != 0 ||
        signature[3] != 0) {

        return fail("Assinatura PE invalida.");
    }

    // --------------------------------------------------
    // CABECALHO COFF
    // --------------------------------------------------

    const std::size_t coff =
            static_cast<std::size_t>(peOffset) + 4;

    unsigned char coffData[20];

    if (!read(
            coff,
            coffData,
            sizeof(coffData)
    )) {
        return fail("Falha ao ler cabecalho COFF.");
    }

    const uint16_t machine =
            u16(coffData);

    const unsigned count =
            u16(coffData + 2);

    const uint32_t timestamp =
            u32(coffData + 4);

    const uint32_t symbolTable =
            u32(coffData + 8);

    const uint32_t symbolCount =
            u32(coffData + 12);

    const uint16_t optionalSize =
            u16(coffData + 16);

    const uint16_t characteristics =
            u16(coffData + 18);

    (void) symbolTable;
    (void) symbolCount;

    if (machine != 0x8664) {
        return fail(
                "Arquitetura diferente de AMD64."
        );
    }

    if (count == 0 || count > MAX_SECTIONS) {
        return fail(
                "Quantidade de secoes invalida."
        );
    }

    // --------------------------------------------------
    // OPTIONAL HEADER PE32+
    // --------------------------------------------------

    const std::size_t opt =
            coff + 20;

    if (optionalSize < 112 ||
        !fits(opt, optionalSize, size)) {

        return fail(
                "Optional Header incompleto."
        );
    }

    unsigned char optional[112];

    if (!read(
            opt,
            optional,
            sizeof(optional)
    )) {
        return fail(
                "Falha ao ler Optional Header."
        );
    }

    if (u16(optional) != 0x20B) {
        return fail(
                "Formato diferente de PE32+."
        );
    }

    const uint32_t entry =
            u32(optional + 16);

    const uint64_t imageBase =
            u64(optional + 24);

    const uint32_t sectionAlignment =
            u32(optional + 32);

    const uint32_t fileAlignment =
            u32(optional + 36);

    const uint32_t imageSize =
            u32(optional + 56);

    const uint32_t headers =
            u32(optional + 60);

    const uint32_t checksum =
            u32(optional + 64);

    const uint16_t subsystem =
            u16(optional + 68);

    const uint16_t dllCharacteristics =
            u16(optional + 70);

    const uint64_t stackReserve =
            u64(optional + 72);

    const uint64_t stackCommit =
            u64(optional + 80);

    const uint64_t heapReserve =
            u64(optional + 88);

    const uint64_t heapCommit =
            u64(optional + 96);

    const uint32_t loaderFlags =
            u32(optional + 104);

    const uint32_t directoryCount =
            u32(optional + 108);

    // --------------------------------------------------
    // ALINHAMENTOS
    // --------------------------------------------------

    if (!validFileAlignment(
            fileAlignment,
            sectionAlignment
    )) {
        return fail(
                "FileAlignment ou SectionAlignment invalido."
        );
    }

    // --------------------------------------------------
    // DIMENSOES DA IMAGEM
    // --------------------------------------------------

    if (imageSize == 0 ||
        headers == 0 ||
        headers > imageSize ||
        headers > size) {

        return fail(
                "Dimensoes da imagem invalidas."
        );
    }

    if (imageSize > IMAGE_LIMIT) {
        return fail(
                "Imagem PE acima do limite de 384 MiB."
        );
    }

    if (imageSize % sectionAlignment != 0) {
        return fail(
                "SizeOfImage nao respeita SectionAlignment."
        );
    }

    if (headers % fileAlignment != 0) {
        return fail(
                "SizeOfHeaders nao respeita FileAlignment."
        );
    }

    // --------------------------------------------------
    // DIRETORIOS DE DADOS
    // --------------------------------------------------

    const std::size_t availableDirectories =
            (optionalSize - 112) / 8;

    if (directoryCount > availableDirectories) {
        return fail(
                "NumberOfRvaAndSizes excede Optional Header."
        );
    }

    if (directoryCount > 16) {
        return fail(
                "Quantidade de diretorios PE nao suportada."
        );
    }

    uint32_t importRva = 0;
    uint32_t importSize = 0;

    uint32_t relocRva = 0;
    uint32_t relocSize = 0;

    for (uint32_t i = 0;
         i < directoryCount;
         ++i) {

        unsigned char directory[8];

        const std::size_t directoryOffset =
                opt + 112 + i * 8;

        if (!read(
                directoryOffset,
                directory,
                sizeof(directory)
        )) {
            return fail(
                    "Falha ao ler diretorio de dados PE."
            );
        }

        const uint32_t rva =
                u32(directory);

        const uint32_t dirSize =
                u32(directory + 4);

        if ((rva == 0) != (dirSize == 0)) {
            return fail(
                    "Diretorio PE possui RVA ou tamanho incompleto."
            );
        }

        if (rva == 0 && dirSize == 0) {
            continue;
        }

        // IMAGE_DIRECTORY_ENTRY_SECURITY:
        // O campo aponta para um offset no arquivo,
        // nao para um RVA da imagem.

        if (i == 4) {

            if (!fits(rva, dirSize, size)) {
                return fail(
                        "Certificado PE fora do arquivo."
                );
            }

        } else {

            if (!fits(rva, dirSize, imageSize)) {
                return fail(
                        "Diretorio PE fora dos limites da imagem."
                );
            }
        }

        if (i == 1) {
            importRva = rva;
            importSize = dirSize;
        }

        if (i == 5) {
            relocRva = rva;
            relocSize = dirSize;
        }
    }

    // --------------------------------------------------
    // TABELA DE SECOES
    // --------------------------------------------------

    const std::size_t table =
            opt + optionalSize;

    if (!fits(
            table,
            static_cast<uint64_t>(count) * 40,
            headers
    )) {
        return fail(
                "Tabela de secoes fora de SizeOfHeaders."
        );
    }

    if (!fits(
            table,
            static_cast<uint64_t>(count) * 40,
            size
    )) {
        return fail(
                "Tabela de secoes fora do arquivo."
        );
    }

    std::vector<Section> sections;

    try {
        sections.reserve(count);
    } catch (...) {
        return fail(
                "Falha ao reservar tabela de secoes."
        );
    }

    // --------------------------------------------------
    // LEITURA E VALIDACAO DAS SECOES
    // --------------------------------------------------

    for (unsigned i = 0; i < count; ++i) {

        unsigned char data[40];

        const std::size_t offset =
                table + i * 40;

        if (!read(offset, data, sizeof(data))) {
            return fail(
                    "Falha ao ler tabela de secoes."
            );
        }

        Section section;

        section.name =
                sectionName(data);

        section.virtualSize =
                u32(data + 8);

        section.rva =
                u32(data + 12);

        section.rawSize =
                u32(data + 16);

        section.rawOffset =
                u32(data + 20);

        section.characteristics =
                u32(data + 36);

        const uint32_t span =
                sectionSpan(section);

        if (span == 0) {
            return fail(
                    "Secao sem tamanho virtual ou bruto."
            );
        }

        if (section.rva % sectionAlignment != 0) {
            return fail(
                    "RVA de secao fora do alinhamento."
            );
        }

        if (section.rva < headers) {
            return fail(
                    "Secao virtual invade os cabecalhos."
            );
        }

        if (!fits(
                section.rva,
                span,
                imageSize
        )) {
            return fail(
                    "Secao ultrapassa SizeOfImage."
            );
        }

        if (section.rawSize > 0) {

            if (section.rawOffset % fileAlignment != 0 ||
                section.rawSize % fileAlignment != 0) {

                return fail(
                        "Dados brutos de secao desalinhados."
                );
            }

            if (section.rawOffset < headers) {
                return fail(
                        "Secao invade os cabecalhos do arquivo."
                );
            }

            if (!fits(
                    section.rawOffset,
                    section.rawSize,
                    size
            )) {
                return fail(
                        "Dados brutos de secao fora do arquivo."
                );
            }
        }

        // Verifica sobreposicao virtual.

        for (const Section& previous : sections) {

            const uint64_t aStart =
                    section.rva;

            const uint64_t aEnd =
                    aStart + span;

            const uint64_t bStart =
                    previous.rva;

            const uint64_t bEnd =
                    bStart + sectionSpan(previous);

            if (aStart < bEnd &&
                bStart < aEnd) {

                return fail(
                        "Secoes virtuais sobrepostas."
                );
            }
        }

        // Verifica sobreposicao dos dados brutos.

        if (section.rawSize > 0) {

            for (const Section& previous : sections) {

                if (previous.rawSize == 0) {
                    continue;
                }

                const uint64_t aStart =
                        section.rawOffset;

                const uint64_t aEnd =
                        aStart + section.rawSize;

                const uint64_t bStart =
                        previous.rawOffset;

                const uint64_t bEnd =
                        bStart + previous.rawSize;

                if (aStart < bEnd &&
                    bStart < aEnd) {

                    return fail(
                            "Dados brutos de secoes sobrepostos."
                    );
                }
            }
        }

        sections.push_back(
                std::move(section)
        );
    }

    // --------------------------------------------------
    // VALIDACAO DOS DIRETORIOS CONTRA AS SECOES
    // --------------------------------------------------

    for (uint32_t i = 0;
         i < directoryCount;
         ++i) {

        unsigned char directory[8];

        const std::size_t directoryOffset =
                opt + 112 + i * 8;

        if (!read(
                directoryOffset,
                directory,
                sizeof(directory)
        )) {
            return fail(
                    "Falha ao validar diretorios PE."
            );
        }

        const uint32_t rva =
                u32(directory);

        const uint32_t dirSize =
                u32(directory + 4);

        if (rva == 0 || dirSize == 0) {
            continue;
        }

        // Certificado usa offset de arquivo.

        if (i == 4) {
            continue;
        }

        if (!isRangeMapped(
                rva,
                dirSize,
                headers,
                sections
        )) {
            return fail(
                    "Diretorio PE nao pertence a dados mapeados."
            );
        }
    }

    // --------------------------------------------------
    // ENTRY POINT
    // --------------------------------------------------

    if (entry != 0 && entry >= imageSize) {
        return fail(
                "EntryPoint fora dos limites da imagem."
        );
    }

    if (entry != 0 &&
        !isExecutableEntry(entry, sections)) {

        return fail(
                "EntryPoint nao esta em secao executavel."
        );
    }

    // --------------------------------------------------
    // MAPEAMENTO DA IMAGEM EM MEMORIA
    // --------------------------------------------------

    std::vector<unsigned char> image;

    try {
        image.assign(imageSize, 0);
    } catch (...) {
        return fail(
                "Falha ao alocar imagem PE."
        );
    }

    // Copia cabecalhos.

    if (!readChunks(
            read,
            0,
            image.data(),
            headers
    )) {
        return fail(
                "Falha ao copiar cabecalhos para imagem."
        );
    }

    // Copia dados brutos das secoes para seus RVAs.

    for (const Section& section : sections) {

        if (section.rawSize == 0) {
            continue;
        }

        if (!readChunks(
                read,
                section.rawOffset,
                image.data() + section.rva,
                section.rawSize
        )) {
            return fail(
                    "Falha ao mapear dados de secao."
            );
        }
    }

    // --------------------------------------------------
    // VALIDACAO DA INTEGRIDADE DOS DADOS
    // --------------------------------------------------

    unsigned rawVerified = 0;
    unsigned zeroFillVerified = 0;

    for (const Section& section : sections) {

        if (!verifyRawData(
                read,
                image,
                section
        )) {
            return fail(
                    "Falha na integridade dos dados brutos."
            );
        }

        if (section.rawSize > 0) {
            ++rawVerified;
        }

        if (!verifyZeroFill(
                image,
                section
        )) {
            return fail(
                    "Falha na verificacao de zero-fill."
            );
        }

        if (section.virtualSize > section.rawSize) {
            ++zeroFillVerified;
        }
    }

    // --------------------------------------------------
    // VALIDACAO DAS IMPORTACOES
    // --------------------------------------------------

    const ImportResult imports =
            verifyImports(
                    image,
                    importRva,
                    importSize,
                    headers,
                    sections
            );

    if (!imports.ok) {
        return fail(imports.error);
    }

    // --------------------------------------------------
    // RELATORIO
    // --------------------------------------------------

    std::ostringstream report;

    report << "PES 2019 NATIVE\n";
    report << "TESTE DO CARREGADOR PE\n";
    report << "========================================\n";

    report << "Formato: PE32+ / AMD64\n";

    report << "Machine: 0x"
           << std::hex << machine
           << std::dec << "\n";

    report << "Timestamp: "
           << timestamp << "\n";

    report << "Characteristics: 0x"
           << std::hex << characteristics
           << std::dec << "\n";

    report << "ImageBase: 0x"
           << std::hex << imageBase
           << std::dec << "\n";

    report << "SectionAlignment: 0x"
           << std::hex << sectionAlignment
           << std::dec << "\n";

    report << "FileAlignment: 0x"
           << std::hex << fileAlignment
           << std::dec << "\n";

    report << "SizeOfImage: "
           << imageSize << " bytes\n";

    report << "SizeOfHeaders: "
           << headers << " bytes\n";

    report << "Entry RVA: 0x"
           << std::hex << entry
           << std::dec << "\n";

    report << "Subsystem: 0x"
           << std::hex << subsystem
           << std::dec << "\n";

    report << "DLL Characteristics: 0x"
           << std::hex << dllCharacteristics
           << std::dec << "\n";

    report << "Checksum: 0x"
           << std::hex << checksum
           << std::dec << "\n";

    report << "Stack Reserve: "
           << stackReserve << " bytes\n";

    report << "Stack Commit: "
           << stackCommit << " bytes\n";

    report << "Heap Reserve: "
           << heapReserve << " bytes\n";

    report << "Heap Commit: "
           << heapCommit << " bytes\n";

    report << "Loader Flags: 0x"
           << std::hex << loaderFlags
           << std::dec << "\n";

    report << "Diretorios declarados: "
           << directoryCount << "\n";

    report << "Secoes validadas: "
           << sections.size() << "\n";

    report << "Secoes com dados copiados: "
           << rawVerified << "\n";

    report << "Secoes com zero-fill: "
           << zeroFillVerified << "\n";

    report << "Integridade dos dados: APROVADA\n";

    report << "Diretorio de relocations: ";

    if (relocRva == 0 || relocSize == 0) {
        report << "AUSENTE\n";
    } else {
        report << "PRESENTE (RVA 0x"
               << std::hex << relocRva
               << ", tamanho 0x" << relocSize
               << std::dec << ")\n";
    }

    report << "DLLs importadas: "
           << imports.dllCount << "\n";

    report << "Funcoes importadas: "
           << imports.functionCount << "\n";

    report << "Importacoes por nome: "
           << imports.namedCount << "\n";

    report << "Importacoes por ordinal: "
           << imports.ordinalCount << "\n";

    report << "Importacoes vinculadas: "
           << imports.boundCount << "\n";

    report << "Tabela de importacoes: APROVADA\n";

    report << "Memoria liberada: SIM\n";
    report << "Execucao: NAO\n";

    report << "========================================\n";
    report << "Resultado: CABECALHOS E MAPEAMENTO APROVADOS\n";

    return report.str();
}

} // namespace

// ======================================================
// TESTE POR BUFFER / BYTEARRAY
// ======================================================

std::string testPeLoad(
        const unsigned char* file,
        std::size_t size
) {
    if (file == nullptr || size == 0) {
        return fail(
                "Buffer de entrada invalido."
        );
    }

    if (size > FILE_LIMIT) {
        return fail(
                "Arquivo acima do limite de 512 MiB."
        );
    }

    Reader read =
            [file, size](
                    std::size_t offset,
                    unsigned char* destination,
                    std::size_t length
            ) -> bool {

        if (!fits(offset, length, size)) {
            return false;
        }

        if (length == 0) {
            return true;
        }

        if (destination == nullptr) {
            return false;
        }

        std::memcpy(
                destination,
                file + offset,
                length
        );

        return true;
    };

    try {
        return loadImage(read, size);

    } catch (const std::bad_alloc&) {
        return fail(
                "Memoria insuficiente durante a analise."
        );

    } catch (...) {
        return fail(
                "Erro inesperado durante a analise PE."
        );
    }
}

// ======================================================
// TESTE POR DESCRITOR DE ARQUIVO ANDROID
// ======================================================

std::string testPeLoadFd(int fd) {

    if (fd < 0) {
        return fail(
                "Descritor de arquivo invalido."
        );
    }

    struct stat fileInfo {};

    if (fstat(fd, &fileInfo) != 0) {
        return fail(
                "Nao foi possivel consultar o arquivo."
        );
    }

    if (!S_ISREG(fileInfo.st_mode)) {
        return fail(
                "O descritor nao aponta para arquivo regular."
        );
    }

    if (fileInfo.st_size <= 0) {
        return fail(
                "Arquivo vazio ou tamanho invalido."
        );
    }

    if (static_cast<uint64_t>(fileInfo.st_size) >
        FILE_LIMIT) {

        return fail(
                "Arquivo acima do limite de 512 MiB."
        );
    }

    const std::size_t size =
            static_cast<std::size_t>(
                    fileInfo.st_size
            );

    Reader read =
            [fd, size](
                    std::size_t offset,
                    unsigned char* destination,
                    std::size_t length
            ) -> bool {

        if (!fits(offset, length, size)) {
            return false;
        }

        if (length == 0) {
            return true;
        }

        if (destination == nullptr) {
            return false;
        }

        std::size_t processed = 0;

        while (processed < length) {

            const ssize_t result =
                    pread(
                            fd,
                            destination + processed,
                            length - processed,
                            static_cast<off_t>(
                                    offset + processed
                            )
                    );

            if (result < 0) {

                if (errno == EINTR) {
                    continue;
                }

                return false;
            }

            if (result == 0) {
                return false;
            }

            processed +=
                    static_cast<std::size_t>(result);
        }

        return true;
    };

    try {
        return loadImage(read, size);

    } catch (const std::bad_alloc&) {
        return fail(
                "Memoria insuficiente durante a analise."
        );

    } catch (...) {
        return fail(
                "Erro inesperado durante a analise PE."
        );
    }
}
