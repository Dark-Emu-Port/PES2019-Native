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
#include <limits>
#include <unistd.h>
#include <sys/stat.h>

namespace {

constexpr std::size_t IMAGE_LIMIT =
        384ULL * 1024 * 1024;

constexpr std::size_t FILE_LIMIT =
        512ULL * 1024 * 1024;

constexpr std::size_t CHUNK_SIZE =
        1024ULL * 1024;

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

struct Section {
    uint32_t rva;
    uint32_t rawOffset;
    uint32_t rawSize;
    uint32_t virtualSize;
};

using Reader = std::function<bool(
        std::size_t,
        unsigned char*,
        std::size_t)>;

std::string fail(const char* reason) {
    return std::string("RESULTADO: NÃO CARREGADO\n")
            + reason;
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

std::string loadImage(const Reader& read,
                      std::size_t size) {
    if (size < 64 || size > FILE_LIMIT)
        return fail("Tamanho de arquivo inválido.");

    unsigned char dos[64];

    if (!read(0, dos, sizeof(dos)) ||
        u16(dos) != 0x5A4D)
        return fail("Cabeçalho MZ inválido.");

    const std::size_t pe = u32(dos + 0x3C);
    unsigned char coff[24];

    if (!fits(pe, sizeof(coff), size) ||
        !read(pe, coff, sizeof(coff)) ||
        u32(coff) != 0x00004550)
        return fail("Cabeçalho PE inválido.");

    if (u16(coff + 4) != 0x8664)
        return fail("O teste exige um executável AMD64.");

    const unsigned count = u16(coff + 6);
    const std::size_t optSize = u16(coff + 20);
    const std::size_t opt = pe + 24;

    if (!count || count > 96 ||
        optSize < 64 || !fits(opt, optSize, size))
        return fail("Cabeçalho opcional inválido.");

    unsigned char optional[64];

    if (!read(opt, optional, sizeof(optional)) ||
        u16(optional) != 0x20B)
        return fail("Cabeçalho PE32+ inválido.");

    const uint32_t entry = u32(optional + 16);
    const uint32_t imageSize = u32(optional + 56);
    const uint32_t headers = u32(optional + 60);
    const std::size_t table = opt + optSize;

    if (!imageSize || !headers ||
        headers > imageSize || headers > size ||
        !fits(table, count * 40ULL, headers) ||
        (entry != 0 && entry >= imageSize))
        return fail("Dimensões ou tabela de seções inválidas.");

    if (imageSize > IMAGE_LIMIT)
        return fail("Imagem PE acima do limite de 384 MiB.");

    std::vector<Section> sections;
    sections.reserve(count);

    for (unsigned i = 0; i < count; ++i) {
        unsigned char s[40];

        if (!read(table + i * 40ULL, s, sizeof(s)))
            return fail("Falha ao ler tabela de seções.");

        Section section{
            u32(s + 12),
            u32(s + 20),
            u32(s + 16),
            u32(s + 8)
        };

        const auto span = std::max(
                section.rawSize, section.virtualSize);

        if (!fits(section.rva, span, imageSize) ||
            (span && section.rva < headers) ||
            (section.rawSize &&
             !fits(section.rawOffset, section.rawSize, size)))
            return fail("Seção fora dos limites.");

        for (const auto& previous : sections) {
            const auto prevSpan = std::max(
                    previous.rawSize, previous.virtualSize);

            if (span && prevSpan &&
                uint64_t(section.rva) <
                    uint64_t(previous.rva) + prevSpan &&
                uint64_t(previous.rva) <
                    uint64_t(section.rva) + span)
                return fail("Seções virtuais sobrepostas.");
        }

        sections.push_back(section);
    }

    // Inicialização com zeros, inclusive para áreas BSS.
    std::unique_ptr<unsigned char[]> image(
            new (std::nothrow) unsigned char[imageSize]());

    if (!image)
        return fail("Falha ao reservar memória.");

    if (!readChunks(read, 0, image.get(), headers))
        return fail("Falha ao copiar cabeçalhos.");

    unsigned copied = 0;

    for (const auto& s : sections) {
        if (!s.rawSize) continue;

        if (!readChunks(read, s.rawOffset,
                        image.get() + s.rva, s.rawSize))
            return fail("Falha ao copiar dados de seção.");

        ++copied;
    }

    image.reset();

    std::ostringstream report;
    report << "PE32+ / AMD64"
           << "\nEntrada: " << size << " bytes"
           << "\nImagem: " << imageSize << " bytes"
           << "\nSeções validadas: " << count
           << "\nSeções com dados copiados: " << copied
           << "\nEntry RVA: 0x" << std::hex << entry
           << "\nMemória liberada: SIM"
           << "\nExecução: NÃO"
           << "\nResultado: CARREGAMENTO APROVADO";

    return report.str();
}

} // namespace

std::string testPeLoad(const unsigned char* file,
                       std::size_t size) {
    if (!file) return fail("Arquivo não informado.");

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

std::string testPeLoadFd(int fd) {
    struct stat info{};

    if (fd < 0 || fstat(fd, &info) != 0 ||
        !S_ISREG(info.st_mode) || info.st_size <= 0)
        return fail("Descritor inválido ou arquivo não regular.");

    if (uint64_t(info.st_size) > FILE_LIMIT)
        return fail("Arquivo acima do limite de 512 MiB.");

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
                    fd, dest, length,
                    static_cast<off_t>(offset));

            if (n < 0 && errno == EINTR)
                continue;

            if (n <= 0)
                return false;

            const auto amount = static_cast<std::size_t>(n);
            offset += amount;
            dest += amount;
            length -= amount;
        }
        return true;
    };

    return loadImage(read, size);
}
