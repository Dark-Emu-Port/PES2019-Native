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

#include <unistd.h>
#include <sys/stat.h>

namespace {

constexpr std::size_t IMAGE_LIMIT =
        384ULL * 1024 * 1024;

constexpr std::size_t FILE_LIMIT =
        512ULL * 1024 * 1024;

constexpr std::size_t CHUNK_SIZE =
        1024ULL * 1024;

constexpr uint32_t SECTION_EXECUTE =
        0x20000000U;

// ==================================================
// ESTRUTURAS E FUNCOES AUXILIARES
// ==================================================

struct Section {
    std::string name;

    uint32_t rva;
    uint32_t rawOffset;
    uint32_t rawSize;
    uint32_t virtualSize;
    uint32_t characteristics;
};

using Reader = std::function<bool(
        std::size_t,
        unsigned char*,
        std::size_t)>;

bool fits(std::size_t offset,
          std::size_t length,
          std::size_t total) {

    return offset <= total &&
           length <= total - offset;
}

uint16_t u16(const unsigned char* p) {
    return uint16_t(p[0]) |
           (uint16_t(p[1]) << 8);
}

uint32_t u32(const unsigned char* p) {
    return uint32_t(p[0]) |
           (uint32_t(p[1]) << 8) |
           (uint32_t(p[2]) << 16) |
           (uint32_t(p[3]) << 24);
}

std::string fail(const char* reason) {
    return std::string("RESULTADO: NAO CARREGADO\n")
            + reason;
}

std::size_t sectionSpan(const Section& s) {
    return std::max(s.rawSize, s.virtualSize);
}

std::string sectionName(const unsigned char* p) {
    std::string name;

    for (unsigned i = 0; i < 8 && p[i] != 0; ++i) {
        const unsigned char c = p[i];

        // Mantem o relatorio seguro para JNI.
        name += (c >= 32 && c <= 126)
                ? static_cast<char>(c)
                : '?';
    }

    return name.empty() ? "(sem nome)" : name;
}

bool readChunks(const Reader& read,
                std::size_t offset,
                unsigned char* dest,
                std::size_t length) {

    while (length > 0) {
        const std::size_t amount =
                std::min(length, CHUNK_SIZE);

        if (!read(offset, dest, amount))
            return false;

        offset += amount;
        dest += amount;
        length -= amount;
    }

    return true;
}

// ==================================================
// VERIFICACAO DOS DADOS COPIADOS
// ==================================================

bool verifyRawData(
        const Reader& read,
        const Section& s,
        const unsigned char* image,
        std::size_t imageSize,
        std::vector<unsigned char>& buffer) {

    if (!fits(s.rva, s.rawSize, imageSize))
        return false;

    std::size_t done = 0;

    while (done < s.rawSize) {
        const std::size_t amount = std::min(
                CHUNK_SIZE,
                std::size_t(s.rawSize) - done
        );

        if (!read(
                std::size_t(s.rawOffset) + done,
                buffer.data(),
                amount)) {
            return false;
        }

        if (std::memcmp(
                image + s.rva + done,
                buffer.data(),
                amount) != 0) {
            return false;
        }

        done += amount;
    }

    return true;
}

// ==================================================
// VERIFICACAO DO PREENCHIMENTO COM ZEROS
// ==================================================

bool verifyZeroFill(
        const Section& s,
        const unsigned char* image,
        std::size_t imageSize) {

    const std::size_t span = sectionSpan(s);

    if (!fits(s.rva, span, imageSize))
        return false;

    if (span <= s.rawSize)
        return true;

    const unsigned char* start =
            image + s.rva + s.rawSize;

    const std::size_t length =
            span - s.rawSize;

    return std::all_of(
            start,
            start + length,
            [](unsigned char value) {
                return value == 0;
            }
    );
}

// ==================================================
// CARREGAMENTO E TESTE DE INTEGRIDADE
// ==================================================

std::string loadImage(const Reader& read,
                      std::size_t size) {

    if (size < 64 || size > FILE_LIMIT)
        return fail("Tamanho de arquivo invalido.");

    unsigned char dos[64];

    if (!read(0, dos, sizeof(dos)) ||
        u16(dos) != 0x5A4D) {
        return fail("Cabecalho MZ invalido.");
    }

    const std::size_t pe = u32(dos + 0x3C);

    unsigned char coff[24];

    if (!fits(pe, sizeof(coff), size) ||
        !read(pe, coff, sizeof(coff)) ||
        u32(coff) != 0x00004550) {
        return fail("Cabecalho PE invalido.");
    }

    if (u16(coff + 4) != 0x8664) {
        return fail("O teste exige um executavel AMD64.");
    }

    const unsigned count = u16(coff + 6);
    const std::size_t optSize = u16(coff + 20);
    const std::size_t opt = pe + 24;

    if (!count || count > 96 ||
        optSize < 64 ||
        !fits(opt, optSize, size)) {
        return fail("Cabecalho opcional invalido.");
    }

    unsigned char optional[64];

    if (!read(opt, optional, sizeof(optional)) ||
        u16(optional) != 0x20B) {
        return fail("Cabecalho PE32+ invalido.");
    }

    const uint32_t entry = u32(optional + 16);
    const uint32_t imageSize = u32(optional + 56);
    const uint32_t headers = u32(optional + 60);

    const std::size_t table = opt + optSize;

    if (!imageSize || !headers ||
        headers > imageSize ||
        headers > size ||
        !fits(table, count * 40ULL, headers) ||
        (entry != 0 && entry >= imageSize)) {
        return fail("Dimensoes ou tabela de secoes invalidas.");
    }

    if (imageSize > IMAGE_LIMIT) {
        return fail("Imagem PE acima do limite de 384 MiB.");
    }

    std::vector<Section> sections;
    sections.reserve(count);

    // ==================================================
    // VALIDACAO DA TABELA DE SECOES
    // ==================================================

    for (unsigned i = 0; i < count; ++i) {
        unsigned char s[40];

        if (!read(table + i * 40ULL, s, sizeof(s)))
            return fail("Falha ao ler tabela de secoes.");

        Section section{
            sectionName(s),
            u32(s + 12),
            u32(s + 20),
            u32(s + 16),
            u32(s + 8),
            u32(s + 36)
        };

        const std::size_t span = sectionSpan(section);

        if (!fits(section.rva, span, imageSize) ||
            (span && section.rva < headers) ||
            (section.rawSize &&
             !fits(section.rawOffset,
                   section.rawSize, size))) {
            return fail("Secao fora dos limites.");
        }

        for (const auto& previous : sections) {
            const std::size_t prevSpan =
                    sectionSpan(previous);

            if (span && prevSpan &&
                uint64_t(section.rva) <
                    uint64_t(previous.rva) + prevSpan &&
                uint64_t(previous.rva) <
                    uint64_t(section.rva) + span) {
                return fail("Secoes virtuais sobrepostas.");
            }
        }

        sections.push_back(section);
    }

    // ==================================================
    // ALOCACAO DA IMAGEM
    // ==================================================

    // A inicializacao com () preenche toda a imagem
    // com zeros antes da copia dos dados.
    std::unique_ptr<unsigned char[]> image(
            new (std::nothrow)
            unsigned char[imageSize]()
    );

    if (!image)
        return fail("Falha ao reservar memoria.");

    if (!readChunks(read, 0, image.get(), headers)) {
        return fail("Falha ao copiar cabecalhos.");
    }

    unsigned copied = 0;

    // ==================================================
    // COPIA DAS SECOES
    // ==================================================

    for (const auto& s : sections) {
        if (!s.rawSize)
            continue;

        if (!readChunks(
                read,
                s.rawOffset,
                image.get() + s.rva,
                s.rawSize)) {
            return fail("Falha ao copiar dados de secao.");
        }

        ++copied;
    }

    // ==================================================
    // INTEGRIDADE DAS SECOES
    // ==================================================

    std::vector<unsigned char> buffer(CHUNK_SIZE);

    unsigned rawApproved = 0;
    unsigned zeroApproved = 0;
    unsigned zeroRequired = 0;

    bool integrityOk = true;
    bool entryFound = false;
    bool entryExecutable = false;

    std::string entrySection = "(nenhuma)";

    std::ostringstream details;

    for (const auto& s : sections) {
        const std::size_t span = sectionSpan(s);

        const bool boundsOk =
                fits(s.rva, span, imageSize);

        bool rawOk = true;
        bool zeroOk = true;

        if (s.rawSize > 0) {
            rawOk = verifyRawData(
                    read,
                    s,
                    image.get(),
                    imageSize,
                    buffer
            );

            if (rawOk)
                ++rawApproved;
        }

        const bool needsZero =
                s.virtualSize > s.rawSize;

        if (needsZero) {
            ++zeroRequired;

            zeroOk = verifyZeroFill(
                    s,
                    image.get(),
                    imageSize
            );

            if (zeroOk)
                ++zeroApproved;
        }

        const bool executable =
                (s.characteristics &
                 SECTION_EXECUTE) != 0;

        if (entry != 0 &&
            entry >= s.rva &&
            uint64_t(entry) <
                uint64_t(s.rva) + span) {

            entryFound = true;
            entryExecutable = executable;
            entrySection = s.name;
        }

        if (!boundsOk || !rawOk || !zeroOk)
            integrityOk = false;

        details << s.name
                << " | Limites: "
                << (boundsOk ? "OK" : "FALHA")
                << " | Dados: "
                << (s.rawSize == 0
                    ? "N/A"
                    : (rawOk ? "OK" : "FALHA"))
                << " | Zeros: "
                << (!needsZero
                    ? "N/A"
                    : (zeroOk ? "OK" : "FALHA"))
                << "\n";
    }

    // ==================================================
    // PONTO DE ENTRADA
    // ==================================================

    // Entry RVA zero indica ausencia de entry point.
    // Nao e considerado falha de integridade da copia.
    if (entry != 0 &&
        (!entryFound || !entryExecutable)) {
        integrityOk = false;
    }

    // ==================================================
    // LIBERACAO DA IMAGEM
    // ==================================================

    image.reset();

    // ==================================================
    // RELATORIO FINAL
    // ==================================================

    std::ostringstream report;

    report << "PE32+ / AMD64"
           << "\nEntrada: " << size << " bytes"
           << "\nImagem: " << imageSize << " bytes"
           << "\nSecoes validadas: " << count
           << "\nSecoes com dados copiados: " << copied
           << "\nEntry RVA: 0x"
           << std::hex << entry << std::dec;

    report << "\n\nINTEGRIDADE DAS SECOES\n"
           << "----------------------------------------\n"
           << details.str();

    report << "\nRESUMO\n"
           << "----------------------------------------\n"
           << "Dados verificados: "
           << rawApproved << " / " << copied << "\n"
           << "Preenchimento zero: "
           << zeroApproved << " / "
           << zeroRequired << "\n"
           << "Limites: OK\n"
           << "Sobreposicao: NAO\n";

    if (entry == 0) {
        report << "Ponto de entrada: AUSENTE\n";
    } else {
        report << "Secao de entrada: "
               << entrySection << "\n"
               << "Entrada em secao executavel: "
               << (entryFound && entryExecutable
                   ? "SIM" : "NAO")
               << "\n";
    }

    report << "Memoria liberada: SIM\n"
           << "Execucao: NAO\n"
           << "Resultado: "
           << (integrityOk
               ? "INTEGRIDADE APROVADA"
               : "INTEGRIDADE REPROVADA");

    return report.str();
}

} // namespace

// ==================================================
// INTERFACE ANTIGA: BYTEARRAY
// ==================================================

std::string testPeLoad(
        const unsigned char* file,
        std::size_t size) {

    if (!file)
        return fail("Arquivo nao informado.");

    Reader read = [file, size](
            std::size_t offset,
            unsigned char* dest,
            std::size_t length) {

        if (!fits(offset, length, size))
            return false;

        std::memcpy(dest, file + offset, length);
        return true;
    };

    return loadImage(read, size);
}

// ==================================================
// INTERFACE NOVA: DESCRITOR DE ARQUIVO
// ==================================================

std::string testPeLoadFd(int fd) {
    struct stat info{};

    if (fd < 0 ||
        fstat(fd, &info) != 0 ||
        !S_ISREG(info.st_mode) ||
        info.st_size <= 0) {
        return fail(
                "Descritor invalido ou arquivo nao regular."
        );
    }

    if (uint64_t(info.st_size) > FILE_LIMIT) {
        return fail("Arquivo acima do limite de 512 MiB.");
    }

    const auto size =
            static_cast<std::size_t>(info.st_size);

    Reader read = [fd, size](
            std::size_t offset,
            unsigned char* dest,
            std::size_t length) {

        if (!fits(offset, length, size))
            return false;

        while (length > 0) {
            const ssize_t n = pread(
                    fd,
                    dest,
                    length,
                    static_cast<off_t>(offset)
            );

            if (n < 0 && errno == EINTR)
                continue;

            if (n <= 0)
                return false;

            const auto amount =
                    static_cast<std::size_t>(n);

            offset += amount;
            dest += amount;
            length -= amount;
        }

        return true;
    };

    return loadImage(read, size);
}
