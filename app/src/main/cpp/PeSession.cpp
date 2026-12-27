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
#include <iomanip>
#include <cctype>
#include <map>
#include <utility>

namespace {

using U = uint64_t;

// ======================================================
// ESTRUTURAS
// ======================================================

struct Sec {
    U r, v, raw, off, flags;
};

struct ImportEntry {
    std::string dll;
    std::string name;
    std::string category;

    U ordinal = 0;
    U iatRva = 0;

    bool byOrdinal = false;
};

struct Session {
    std::vector<unsigned char> image;
    pesx64::CpuState cpu{};

    U preferred = 0;
    U guestBase = 0;

    U relocCount = 0;
    U relocBlocks = 0;

    bool relocApplied = false;

    std::string relocInfo = "NAO APLICADAS";

    std::vector<ImportEntry> imports;

    U dllCount = 0;
    U namedCount = 0;
    U ordinalCount = 0;

    std::string importInfo = "NAO ANALISADAS";
};

std::mutex mu;
std::unique_ptr<Session> current;

// ======================================================
// FUNCOES BASICAS
// ======================================================

U rd(const unsigned char* p, int n) {
    U v = 0;

    for (int i = 0; i < n; ++i) {
        v |= U(p[i]) << (8 * i);
    }

    return v;
}

void wr64(unsigned char* p, U v) {
    for (int i = 0; i < 8; ++i) {
        p[i] = static_cast<unsigned char>(
            v >> (8 * i)
        );
    }
}

bool fits(U a, U n, U total) {
    return a <= total && n <= total - a;
}

void require(
    bool ok,
    const char* msg = "PE invalido"
) {
    if (!ok) {
        throw std::runtime_error(msg);
    }
}

// ======================================================
// LEITURA DO ARQUIVO
// ======================================================

void readAt(
    int fd,
    U off,
    unsigned char* dst,
    U n,
    U size
) {
    require(
        fits(off, n, size),
        "Leitura fora do arquivo"
    );

    while (n) {
        size_t chunk = static_cast<size_t>(
            std::min<U>(n, 1024 * 1024)
        );

        ssize_t r = pread(
            fd,
            dst,
            chunk,
            static_cast<off_t>(off)
        );

        if (r < 0 && errno == EINTR) {
            continue;
        }

        require(r > 0, "Falha de leitura");

        dst += r;
        off += static_cast<U>(r);
        n -= static_cast<U>(r);
    }
}

// ======================================================
// VALIDACAO DE RVAS
// ======================================================

bool mapped(
    U r,
    U n,
    U headers,
    const std::vector<Sec>& sections
) {
    if (!n) {
        return false;
    }

    if (fits(r, n, headers)) {
        return true;
    }

    for (const auto& s : sections) {
        if (
            r >= s.r &&
            fits(r - s.r, n, std::max(s.v, s.raw))
        ) {
            return true;
        }
    }

    return false;
}

// ======================================================
// LEITURA DE STRINGS
// ======================================================

std::string readString(
    const Session& s,
    U rva,
    U headers,
    const std::vector<Sec>& sections
) {
    std::string result;

    for (U i = 0; i < 4096; ++i) {
        require(
            fits(rva, i + 1, s.image.size()) &&
            mapped(rva + i, 1, headers, sections),
            "String de importacao fora da imagem"
        );

        unsigned char c = s.image[rva + i];

        if (!c) {
            return result;
        }

        require(
            c >= 32 && c <= 126,
            "String de importacao invalida"
        );

        result.push_back(static_cast<char>(c));
    }

    throw std::runtime_error(
        "String de importacao muito longa"
    );
}

std::string lower(std::string s) {
    for (char& c : s) {
        c = static_cast<char>(
            std::tolower(
                static_cast<unsigned char>(c)
            )
        );
    }

    return s;
}

bool starts(
    const std::string& s,
    const std::string& prefix
) {
    return s.rfind(prefix, 0) == 0;
}

// ======================================================
// CLASSIFICACAO DAS DLLS
// ======================================================

std::string classifyDll(const std::string& dll) {
    const auto n = lower(dll);

    if (
        n == "ucrtbase.dll" ||
        starts(n, "api-ms-win-crt-")
    ) {
        return "UCRT";
    }

    if (
        starts(n, "vcruntime") ||
        starts(n, "msvcp") ||
        starts(n, "concrt") ||
        starts(n, "msvcr")
    ) {
        return "Runtime C/C++";
    }

    if (
        n == "steam_api64.dll" ||
        n == "steam_api.dll" ||
        starts(n, "steam")
    ) {
        return "Steam";
    }

    if (
        n == "d3d11.dll" ||
        n == "d3d12.dll" ||
        n == "dxgi.dll" ||
        starts(n, "d3dcompiler") ||
        starts(n, "xinput") ||
        starts(n, "xaudio") ||
        starts(n, "xapofx")
    ) {
        return "DirectX / Multimedia";
    }

    if (
        n == "kernel32.dll" ||
        n == "kernelbase.dll" ||
        n == "ntdll.dll" ||
        n == "user32.dll" ||
        n == "gdi32.dll" ||
        n == "advapi32.dll" ||
        n == "shell32.dll" ||
        n == "ole32.dll" ||
        n == "oleaut32.dll" ||
        n == "comdlg32.dll" ||
        n == "comctl32.dll" ||
        n == "winmm.dll" ||
        n == "ws2_32.dll" ||
        n == "shlwapi.dll" ||
        n == "version.dll" ||
        n == "imm32.dll" ||
        n == "setupapi.dll" ||
        n == "bcrypt.dll" ||
        n == "crypt32.dll" ||
        starts(n, "api-ms-win-") ||
        starts(n, "ext-ms-win-")
    ) {
        return "Windows";
    }

    return "Outra / desconhecida";
}

// ======================================================
// RELOCACOES PE
// ======================================================

void relocate(
    Session& s,
    U rva,
    U size,
    U headers,
    const std::vector<Sec>& sections
) {
    if (!rva && !size) {
        s.relocInfo =
            "AUSENTE (base preferida mantida)";

        s.guestBase = s.preferred;
        return;
    }

    require(
        rva && size &&
        fits(rva, size, s.image.size()) &&
        mapped(rva, size, headers, sections),
        "Diretorio de relocacoes invalido"
    );

    std::vector<U> targets;

    U pos = rva;
    U end = rva + size;

    while (pos < end) {
        require(
            fits(pos, 8, end),
            "Cabecalho de bloco truncado"
        );

        const auto* p = s.image.data() + pos;

        U page = rd(p, 4);
        U block = rd(p + 4, 4);

        require(
            (page & 0xfff) == 0 &&
            page < s.image.size() &&
            block >= 8 &&
            (block % 2) == 0 &&
            fits(pos, block, end),
            "Bloco de relocacoes invalido"
        );

        ++s.relocBlocks;

        for (U i = 8; i < block; i += 2) {
            U item = rd(
                s.image.data() + pos + i,
                2
            );

            U type = item >> 12;

            // IMAGE_REL_BASED_ABSOLUTE
            if (type == 0) {
                continue;
            }

            // IMAGE_REL_BASED_DIR64
            require(
                type == 10,
                "Tipo de relocacao nao suportado"
            );

            U target = page + (item & 0xfff);

            require(
                fits(target, 8, s.image.size()) &&
                mapped(target, 8, headers, sections),
                "Alvo DIR64 invalido"
            );

            require(
                target + 8 <= rva || target >= end,
                "Alvo dentro da tabela de relocacoes"
            );

            targets.push_back(target);
        }

        pos += block;
    }

    std::sort(targets.begin(), targets.end());

    for (size_t i = 1; i < targets.size(); ++i) {
        require(
            targets[i] >= targets[i - 1] + 8,
            "Relocacoes sobrepostas"
        );
    }

    U delta = s.guestBase - s.preferred;

    for (U target : targets) {
        auto* p = s.image.data() + target;

        wr64(p, rd(p, 8) + delta);
    }

    s.relocCount = targets.size();
    s.relocApplied = true;
    s.relocInfo = "APLICADAS";
}

// ======================================================
// ANALISE DAS IMPORTACOES PE32+
// ======================================================

void analyzeImports(
    Session& s,
    U rva,
    U size,
    U headers,
    const std::vector<Sec>& sections
) {
    if (!rva && !size) {
        s.importInfo = "AUSENTE";
        return;
    }

    require(
        rva && size >= 20 &&
        fits(rva, size, s.image.size()) &&
        mapped(rva, size, headers, sections),
        "Diretorio de importacoes invalido"
    );

    U end = rva + size;
    U pos = rva;

    bool terminated = false;

    while (fits(pos, 20, end)) {
        const auto* p = s.image.data() + pos;

        U originalThunk = rd(p, 4);
        U timestamp = rd(p + 4, 4);
        U forwarder = rd(p + 8, 4);
        U nameRva = rd(p + 12, 4);
        U firstThunk = rd(p + 16, 4);

        if (
            !(originalThunk | timestamp |
              forwarder | nameRva | firstThunk)
        ) {
            terminated = true;
            break;
        }

        require(
            nameRva && firstThunk,
            "Descritor de importacao invalido"
        );

        std::string dll = readString(
            s,
            nameRva,
            headers,
            sections
        );

        require(!dll.empty(), "Nome de DLL vazio");

        const std::string category = classifyDll(dll);

        U lookup = originalThunk
            ? originalThunk
            : firstThunk;

        bool thunkTerminated = false;

        for (U i = 0; i < 65536; ++i) {
            U offset = i * 8;

            require(
                fits(lookup, offset + 8, s.image.size()) &&
                fits(firstThunk, offset + 8, s.image.size()) &&
                mapped(
                    lookup + offset,
                    8,
                    headers,
                    sections
                ) &&
                mapped(
                    firstThunk + offset,
                    8,
                    headers,
                    sections
                ),
                "Thunk fora da imagem"
            );

            U value = rd(
                s.image.data() + lookup + offset,
                8
            );

            if (!value) {
                thunkTerminated = true;
                break;
            }

            require(
                s.imports.size() < 100000,
                "Limite de importacoes excedido"
            );

            ImportEntry item;

            item.dll = dll;
            item.category = category;
            item.iatRva = firstThunk + offset;

            if (value & (1ULL << 63)) {
                require(
                    (value & 0x7fffffffffff0000ULL) == 0,
                    "Ordinal invalido"
                );

                item.byOrdinal = true;
                item.ordinal = value & 0xffff;

                item.name =
                    "#" + std::to_string(item.ordinal);

                ++s.ordinalCount;
            } else {
                require(
                    value <= UINT32_MAX &&
                    mapped(value, 2, headers, sections),
                    "RVA de simbolo invalido"
                );

                item.name = readString(
                    s,
                    value + 2,
                    headers,
                    sections
                );

                require(
                    !item.name.empty(),
                    "Nome de simbolo vazio"
                );

                ++s.namedCount;
            }

            s.imports.push_back(std::move(item));
        }

        require(
            thunkTerminated,
            "Tabela de thunks sem terminador"
        );

        ++s.dllCount;
        pos += 20;
    }

    require(
        terminated,
        "Tabela de importacoes sem terminador"
    );

    s.importInfo =
        "ANALISADAS (IAT nao modificada)";
}

// ======================================================
// RELATORIO DA SESSAO
// ======================================================

std::string report(const Session& s) {
    std::ostringstream o;

    o << "PES 2019 NATIVE\n"
      << "SESSAO PE EM MEMORIA\n"
      << "========================================\n"
      << "Imagem: " << s.image.size() << " bytes\n"
      << "Base local: 0x" << std::hex
      << reinterpret_cast<uintptr_t>(s.image.data())
      << "\nImageBase preferida: 0x" << s.preferred
      << "\nBase virtual convidada: 0x" << s.guestBase
      << "\nRIP virtual convidado: 0x" << s.cpu.rip
      << "\nDelta virtual: 0x"
      << (s.guestBase - s.preferred)
      << std::dec
      << "\nRelocacoes: " << s.relocInfo
      << "\nBlocos: " << s.relocBlocks
      << "\nEntradas DIR64: " << s.relocCount
      << "\n\nANALISE DE IMPORTACOES\n"
      << "========================================\n"
      << "Estado: " << s.importInfo
      << "\nDescritores de DLL: " << s.dllCount
      << "\nTotal: " << s.imports.size()
      << "\nPor nome: " << s.namedCount
      << "\nPor ordinal: " << s.ordinalCount
      << "\nResolvidas: 0"
      << "\nExecucao: NAO\n";

    std::map<
        std::string,
        std::vector<const ImportEntry*>
    > groups;

    for (const auto& item : s.imports) {
        groups[item.dll].push_back(&item);
    }

    for (const auto& group : groups) {
        o << "\n----------------------------------------\n"
          << group.first
          << " | " << classifyDll(group.first)
          << "\nSimbolos: " << group.second.size()
          << "\n";

        for (const auto* item : group.second) {
            o << "  " << item->name
              << " | IAT RVA 0x" << std::hex
              << item->iatRva
              << std::dec
              << " | "
              << (
                  item->byOrdinal
                      ? "ORDINAL"
                      : "IDENTIFICADO"
              )
              << "\n";
        }
    }

    return o.str();
}

// ======================================================
// CARREGAMENTO DO EXECUTAVEL
// ======================================================

std::unique_ptr<Session> load(int fd) {
    struct stat st{};

    require(
        fd >= 0 &&
        fstat(fd, &st) == 0 &&
        S_ISREG(st.st_mode) &&
        st.st_size >= 64 &&
        U(st.st_size) <= 512ULL * 1024 * 1024,
        "Descritor ou tamanho invalido"
    );

    U size = static_cast<U>(st.st_size);

    unsigned char dos[64];
    unsigned char coff[24];
    unsigned char opt[112];

    readAt(fd, 0, dos, 64, size);

    require(
        dos[0] == 'M' && dos[1] == 'Z',
        "Cabecalho MZ invalido"
    );

    U pe = rd(dos + 60, 4);

    readAt(fd, pe, coff, 24, size);

    require(
        !std::memcmp(coff, "PE\0\0", 4) &&
        rd(coff + 4, 2) == 0x8664,
        "Executavel nao e PE AMD64"
    );

    U count = rd(coff + 6, 2);
    U os = rd(coff + 20, 2);
    U op = pe + 24;

    require(
        count && count <= 96 &&
        os >= 112 &&
        fits(op, os, size),
        "Cabecalho PE invalido"
    );

    readAt(fd, op, opt, 112, size);

    require(
        rd(opt, 2) == 0x20b,
        "Formato diferente de PE32+"
    );

    U entry = rd(opt + 16, 4);
    U base = rd(opt + 24, 8);
    U sz = rd(opt + 56, 4);
    U headers = rd(opt + 60, 4);
    U dirs = rd(opt + 108, 4);

    require(
        dirs <= 16 &&
        dirs <= (os - 112) / 8,
        "Diretorios invalidos"
    );

    require(
        sz && sz <= 384ULL * 1024 * 1024 &&
        headers && headers <= sz &&
        headers <= size &&
        entry < sz &&
        base <= UINT64_MAX - sz,
        "Tamanho ou base invalida"
    );

    U relocRva = 0;
    U relocSize = 0;
    U importRva = 0;
    U importSize = 0;

    // IMAGE_DIRECTORY_ENTRY_IMPORT
    if (dirs > 1) {
        unsigned char d[8];

        readAt(
            fd,
            op + 112 + 8,
            d,
            8,
            size
        );

        importRva = rd(d, 4);
        importSize = rd(d + 4, 4);
    }

    // IMAGE_DIRECTORY_ENTRY_BASERELOC
    if (dirs > 5) {
        unsigned char d[8];

        readAt(
            fd,
            op + 112 + 5 * 8,
            d,
            8,
            size
        );

        relocRva = rd(d, 4);
        relocSize = rd(d + 4, 4);
    }

    U table = op + os;

    require(
        fits(table, count * 40, headers),
        "Tabela de secoes invalida"
    );

    std::vector<Sec> sections;
    bool executable = false;

    for (U i = 0; i < count; ++i) {
        unsigned char b[40];

        readAt(
            fd,
            table + i * 40,
            b,
            40,
            size
        );

        Sec s{
            rd(b + 12, 4),
            rd(b + 8, 4),
            rd(b + 16, 4),
            rd(b + 20, 4),
            rd(b + 36, 4)
        };

        U n = std::max(s.v, s.raw);

        require(
            n && s.r >= headers &&
            fits(s.r, n, sz),
            "Secao fora da imagem"
        );

        if (s.raw) {
            require(
                s.off >= headers &&
                fits(s.off, s.raw, size),
                "Dados de secao invalidos"
            );
        }

        for (const auto& p : sections) {
            require(
                s.r >= p.r + std::max(p.v, p.raw) ||
                p.r >= s.r + n,
                "Secoes sobrepostas"
            );
        }

        if (
            entry >= s.r &&
            entry - s.r < s.v &&
            (s.flags & 0x20000000)
        ) {
            executable = true;
        }

        sections.push_back(s);
    }

    require(
        entry && executable,
        "Entrada invalida"
    );

    auto s = std::make_unique<Session>();

    s->image.resize(sz);

    readAt(
        fd,
        0,
        s->image.data(),
        headers,
        size
    );

    for (const auto& p : sections) {
        if (p.raw) {
            readAt(
                fd,
                p.off,
                s->image.data() + p.r,
                p.raw,
                size
            );
        }
    }

    s->preferred = base;

    // Base virtual de teste.
    // Se nao houver relocacoes, relocate()
    // restaura a base preferida.
    constexpr U shift = 0x10000000ULL;

    require(
        base <= UINT64_MAX - shift - sz,
        "Base virtual invalida"
    );

    s->guestBase = base + shift;

    relocate(
        *s,
        relocRva,
        relocSize,
        headers,
        sections
    );

    s->cpu.rip = s->guestBase + entry;

    analyzeImports(
        *s,
        importRva,
        importSize,
        headers,
        sections
    );

    return s;
}

} // namespace

// ======================================================
// JNI - ABRIR SESSAO
// ======================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_PeSession_nativeOpen(
    JNIEnv* env,
    jobject,
    jint fd
) {
    try {
        auto s = load(fd);
        auto msg = report(*s);

        std::lock_guard<std::mutex> lock(mu);

        current = std::move(s);

        return env->NewStringUTF(msg.c_str());

    } catch (const std::exception& ex) {
        std::string msg =
            std::string("ERRO: ") +
            ex.what() +
            ". Sessao anterior preservada.";

        return env->NewStringUTF(msg.c_str());

    } catch (...) {
        return env->NewStringUTF(
            "ERRO: falha ao carregar. "
            "Sessao anterior preservada."
        );
    }
}

// ======================================================
// JNI - CONSULTAR SESSAO
// ======================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_PeSession_nativeStatus(
    JNIEnv* env,
    jobject
) {
    try {
        std::lock_guard<std::mutex> lock(mu);

        auto msg = current
            ? report(*current)
            : "Nenhuma sessao ativa.";

        return env->NewStringUTF(msg.c_str());

    } catch (...) {
        return env->NewStringUTF(
            "Erro ao consultar sessao."
        );
    }
}

// ======================================================
// JNI - ENCERRAR SESSAO
// ======================================================

extern "C" JNIEXPORT void JNICALL
Java_com_pesnative_PeSession_nativeClose(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(mu);
    current.reset();
}

// ======================================================
// JNI - EXPORTAR NOMES DAS FUNCOES UCRT
// ======================================================

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_pesnative_PeSession_nativeUcrtNames(
    JNIEnv* env,
    jobject
) {
    try {
        std::vector<std::string> names;

        {
            std::lock_guard<std::mutex> lock(mu);

            if (current) {
                for (const auto& item : current->imports) {
                    if (
                        !item.byOrdinal &&
                        item.category == "UCRT"
                    ) {
                        names.push_back(item.name);
                    }
                }
            }
        }

        // Ordenar e remover nomes duplicados.
        std::sort(
            names.begin(),
            names.end()
        );

        names.erase(
            std::unique(
                names.begin(),
                names.end()
            ),
            names.end()
        );

        // Criar Array<String> para o Kotlin.
        jclass stringClass = env->FindClass(
            "java/lang/String"
        );

        if (!stringClass) {
            return nullptr;
        }

        jobjectArray result = env->NewObjectArray(
            static_cast<jsize>(names.size()),
            stringClass,
            nullptr
        );

        env->DeleteLocalRef(stringClass);

        if (!result) {
            return nullptr;
        }

        for (size_t i = 0; i < names.size(); ++i) {
            jstring name = env->NewStringUTF(
                names[i].c_str()
            );

            if (!name) {
                return nullptr;
            }

            env->SetObjectArrayElement(
                result,
                static_cast<jsize>(i),
                name
            );

            env->DeleteLocalRef(name);

            if (env->ExceptionCheck()) {
                return nullptr;
            }
        }

        return result;

    } catch (...) {
        if (!env->ExceptionCheck()) {
            jclass errorClass = env->FindClass(
                "java/lang/RuntimeException"
            );

            if (errorClass) {
                env->ThrowNew(
                    errorClass,
                    "Falha ao consultar importacoes UCRT."
                );

                env->DeleteLocalRef(errorClass);
            }
        }

        return nullptr;
    }
}
