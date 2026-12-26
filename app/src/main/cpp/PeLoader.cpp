#include "PeLoader.h"

#include <cstdint>
#include <cstring>
#include <memory>
#include <new>
#include <sstream>
#include <vector>

namespace {
constexpr std::size_t LIMIT = 128ULL * 1024 * 1024;

bool fits(std::size_t offset, std::size_t length, std::size_t total) {
    return offset <= total && length <= total - offset;
}

uint16_t u16(const unsigned char* p) {
    return static_cast<uint16_t>(p[0] | (p[1] << 8));
}

uint32_t u32(const unsigned char* p) {
    return uint32_t(p[0]) | (uint32_t(p[1]) << 8) |
           (uint32_t(p[2]) << 16) | (uint32_t(p[3]) << 24);
}

struct Section {
    uint32_t rva;
    uint32_t rawOffset;
    uint32_t rawSize;
    uint32_t virtualSize;
};
}

std::string testPeLoad(const unsigned char* file, std::size_t size) {
    auto fail = [](const char* reason) {
        return std::string("RESULTADO: NÃO CARREGADO\n") + reason;
    };

    if (!file || !fits(0, 64, size) || u16(file) != 0x5A4D)
        return fail("Cabeçalho MZ inválido.");

    const std::size_t pe = u32(file + 0x3C);
    if (!fits(pe, 24, size) || u32(file + pe) != 0x00004550)
        return fail("Cabeçalho PE inválido.");

    if (u16(file + pe + 4) != 0x8664)
        return fail("O teste exige um executável AMD64.");

    const unsigned count = u16(file + pe + 6);
    const std::size_t optSize = u16(file + pe + 20);
    const std::size_t opt = pe + 24;
    if (!count || count > 96 || optSize < 64 ||
        !fits(opt, optSize, size) || u16(file + opt) != 0x20B)
        return fail("Cabeçalho PE32+ inválido.");

    const uint32_t entry = u32(file + opt + 16);
    const uint32_t imageSize = u32(file + opt + 56);
    const uint32_t headers = u32(file + opt + 60);
    const std::size_t table = opt + optSize;

    if (!imageSize || !headers || headers > imageSize ||
        headers > size || !fits(table, count * 40ULL, headers) ||
        (entry != 0 && entry >= imageSize))
        return fail("Dimensões ou tabela de seções inválidas.");

    if (imageSize > LIMIT)
        return "RESULTADO: NÃO CARREGADO\nImagem: " +
            std::to_string(imageSize) +
            " bytes\nLimite do teste: 134217728 bytes (128 MiB).";

    std::vector<Section> sections;
    for (unsigned i = 0; i < count; ++i) {
        const auto* s = file + table + i * 40;
        Section section{u32(s + 12), u32(s + 20),
                        u32(s + 16), u32(s + 8)};
        const auto span = section.rawSize > section.virtualSize
            ? section.rawSize : section.virtualSize;
        if (!fits(section.rva, span, imageSize) ||
            (span && section.rva < headers) ||
            (section.rawSize &&
             !fits(section.rawOffset, section.rawSize, size)))
            return fail("Seção fora dos limites.");
        for (const auto& previous : sections) {
            const auto prevSpan = previous.rawSize > previous.virtualSize
                ? previous.rawSize : previous.virtualSize;
            if (span && prevSpan &&
                uint64_t(section.rva) < uint64_t(previous.rva) + prevSpan &&
                uint64_t(previous.rva) < uint64_t(section.rva) + span)
                return fail("Seções virtuais sobrepostas.");
        }
        sections.push_back(section);
    }

    std::unique_ptr<unsigned char[]> image(
        new (std::nothrow) unsigned char[imageSize]());
    if (!image) return fail("Falha ao reservar memória.");

    std::memcpy(image.get(), file, headers);
    for (const auto& s : sections) {
        if (s.rawSize)
            std::memcpy(image.get() + s.rva, file + s.rawOffset, s.rawSize);
    }
    image.reset();

    std::ostringstream report;
    report << "PE32+ / AMD64\nImagem: " << imageSize
           << " bytes\nSeções copiadas: " << count
           << "\nEntry RVA: 0x" << std::hex << entry
           << "\nMemória liberada: SIM"
           << "\nExecução: NÃO"
           << "\nResultado: CARREGAMENTO APROVADO";
    return report.str();
}
