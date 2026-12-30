#include <jni.h>

#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <sstream>
#include <vector>
#include <atomic>
#include <algorithm>

#include <sys/types.h>
#include <sys/stat.h>
#include <fcntl.h>
#include <unistd.h>
#include <dirent.h>
#include <limits.h>
#include <exception>

namespace {

static std::atomic<unsigned long> filesystemTestSequence{1};

// ==================================================
// PROTECAO E LIMPEZA DO DIRETORIO TEMPORARIO
// ==================================================

struct TestDirectoryGuard {

    std::string path;
    bool active = false;

    bool cleanup() {

        if (!active || path.empty()) {
            return true;
        }

        DIR* dir = ::opendir(path.c_str());

        if (dir != nullptr) {

            while (dirent* entry = ::readdir(dir)) {

                const char* name = entry->d_name;

                if (std::strcmp(name, ".") == 0 ||
                    std::strcmp(name, "..") == 0) {
                    continue;
                }

                const std::string child =
                    path + "/" + name;

                struct stat info{};

                if (::lstat(child.c_str(), &info) == 0) {

                    if (S_ISDIR(info.st_mode) &&
                        !S_ISLNK(info.st_mode)) {

                        ::rmdir(child.c_str());

                    } else {

                        ::unlink(child.c_str());
                    }
                }
            }

            ::closedir(dir);
        }

        const int result = ::rmdir(path.c_str());

        const bool removed =
            result == 0 ||
            (result == -1 && errno == ENOENT);

        // Mantem a protecao ativa se a limpeza falhar.
        // O destrutor podera tentar novamente.
        if (removed) {
            active = false;
        }

        return removed;
    }

    ~TestDirectoryGuard() {
        cleanup();
    }
};

// ==================================================
// ESCRITA COMPLETA
// ==================================================

static bool writeAll(
    int fd,
    const unsigned char* data,
    size_t size
) {

    size_t offset = 0;

    while (offset < size) {

        const ssize_t written =
            ::write(fd, data + offset, size - offset);

        if (written < 0) {

            if (errno == EINTR) {
                continue;
            }

            return false;
        }

        if (written == 0) {
            return false;
        }

        offset += static_cast<size_t>(written);
    }

    return true;
}

// ==================================================
// LEITURA COMPLETA
// ==================================================

static bool readAll(
    int fd,
    unsigned char* data,
    size_t size
) {

    size_t offset = 0;

    while (offset < size) {

        const ssize_t count =
            ::read(fd, data + offset, size - offset);

        if (count < 0) {

            if (errno == EINTR) {
                continue;
            }

            return false;
        }

        if (count == 0) {
            return false;
        }

        offset += static_cast<size_t>(count);
    }

    return true;
}

// ==================================================
// RESULTADO VISUAL
// ==================================================

static std::string status(bool value) {
    return value ? "OK" : "FALHOU";
}

// ==================================================
// TESTE PRINCIPAL FILESYSTEM
// ==================================================

static std::string runFilesystemTest(
    const std::string& cachePath
) {

    // ----------------------------------------------
    // VALIDACAO DO CACHE PRIVADO
    // ----------------------------------------------

    bool baseValid =
        !cachePath.empty() &&
        cachePath.size() < PATH_MAX;

    struct stat baseInfo{};

    baseValid =
        baseValid &&
        cachePath.front() == '/' &&
        ::stat(cachePath.c_str(), &baseInfo) == 0 &&
        S_ISDIR(baseInfo.st_mode) &&
        ::access(
            cachePath.c_str(),
            W_OK | X_OK
        ) == 0;

    if (!baseValid) {

        return
            "PES 2019 NATIVE\n"
            "TESTE DAS FUNCOES FILESYSTEM UCRT\n"
            "========================================\n"
            "Diretorio privado de cache: FALHOU\n"
            "RESULTADO: REPROVADO\n"
            "Motivo: diretorio base invalido ou sem permissao.\n"
            "Arquivos do usuario: NAO ACESSADOS\n";
    }

    // ----------------------------------------------
    // CRIACAO DE NOME EXCLUSIVO
    // ----------------------------------------------

    const unsigned long sequence =
        filesystemTestSequence.fetch_add(
            1,
            std::memory_order_relaxed
        );

    std::ostringstream uniqueName;

    uniqueName
        << cachePath
        << "/pesnative_fs_test_"
        << static_cast<long long>(::getpid())
        << "_"
        << sequence;

    TestDirectoryGuard guard;

    guard.path = uniqueName.str();

    const bool createRoot =
        ::mkdir(
            guard.path.c_str(),
            S_IRWXU
        ) == 0;

    guard.active = createRoot;

    if (!createRoot) {

        return
            "PES 2019 NATIVE\n"
            "TESTE DAS FUNCOES FILESYSTEM UCRT\n"
            "========================================\n"
            "Criacao da pasta isolada: FALHOU\n"
            "RESULTADO: REPROVADO\n"
            "Arquivos do usuario: NAO ACESSADOS\n";
    }

    // ----------------------------------------------
    // CAMINHOS DE TESTE
    // ----------------------------------------------

    const std::string nested =
        guard.path + "/nested";

    const std::string fileA =
        guard.path + "/sample.bin";

    const std::string fileB =
        guard.path + "/copy.bin";

    const std::string fileC =
        guard.path + "/renamed.bin";

    const std::string emptyFile =
        guard.path + "/empty.tmp";

    const std::string missing =
        guard.path + "/missing.tmp";

    const std::string directoryAsFile =
        nested;

    // ----------------------------------------------
    // 1. MKDIR
    // ----------------------------------------------

    const bool mkdirNested =
        ::mkdir(
            nested.c_str(),
            S_IRWXU
        ) == 0;

    const bool mkdirExistingRejected =
        ::mkdir(
            nested.c_str(),
            S_IRWXU
        ) == -1 &&
        errno == EEXIST;

    // ----------------------------------------------
    // 2. OPEN E WRITE
    // ----------------------------------------------

    const int fd = ::open(
        fileA.c_str(),
        O_CREAT | O_EXCL | O_WRONLY | O_CLOEXEC,
        S_IRUSR | S_IWUSR
    );

    const unsigned char payload[] = {
        0x50, 0x45, 0x53, 0x32,
        0x30, 0x31, 0x39, 0x00,
        0x7F, 0x80, 0xFE, 0xFF,
        0x10, 0x20
    };

    const bool openCreate =
        fd >= 0;

    const bool writeData =
        fd >= 0 &&
        writeAll(
            fd,
            payload,
            sizeof(payload)
        );

    const bool closeWrite =
        fd >= 0 &&
        ::close(fd) == 0;

    // ----------------------------------------------
    // 3. OPEN E READ
    // ----------------------------------------------

    const int readFd = ::open(
        fileA.c_str(),
        O_RDONLY | O_CLOEXEC
    );

    std::vector<unsigned char> readBuffer(
        sizeof(payload),
        0
    );

    const bool openRead =
        readFd >= 0;

    const bool readData =
        readFd >= 0 &&
        readAll(
            readFd,
            readBuffer.data(),
            readBuffer.size()
        );

    const bool binaryIntegrity =
        readData &&
        std::equal(
            readBuffer.begin(),
            readBuffer.end(),
            payload
        );

    const bool closeRead =
        readFd >= 0 &&
        ::close(readFd) == 0;

    // ----------------------------------------------
    // 4. STAT E METADADOS
    // ----------------------------------------------

    struct stat fileInfo{};

    const bool statFile =
        ::stat(
            fileA.c_str(),
            &fileInfo
        ) == 0;

    const bool sizeMetadata =
        statFile &&
        fileInfo.st_size ==
            static_cast<off_t>(sizeof(payload));

    const bool permissionMetadata =
        statFile &&
        (fileInfo.st_mode & S_IRUSR) != 0 &&
        (fileInfo.st_mode & S_IWUSR) != 0;

    // ----------------------------------------------
    // 5. ACCESS
    // ----------------------------------------------

    const bool accessRead =
        ::access(fileA.c_str(), R_OK) == 0;

    const bool accessWrite =
        ::access(fileA.c_str(), W_OK) == 0;

    const bool accessMissingRejected =
        ::access(missing.c_str(), F_OK) == -1 &&
        errno == ENOENT;

    // ----------------------------------------------
    // 6. COPIA INDEPENDENTE
    // ----------------------------------------------

    const int copySourceFd = ::open(
        fileA.c_str(),
        O_RDONLY | O_CLOEXEC
    );

    const int copyTargetFd = ::open(
        fileB.c_str(),
        O_CREAT | O_EXCL | O_WRONLY | O_CLOEXEC,
        S_IRUSR | S_IWUSR
    );

    bool independentCopy = false;

    if (copySourceFd >= 0 &&
        copyTargetFd >= 0) {

        std::vector<unsigned char> copyBuffer(
            sizeof(payload),
            0
        );

        independentCopy =
            readAll(
                copySourceFd,
                copyBuffer.data(),
                copyBuffer.size()
            ) &&
            writeAll(
                copyTargetFd,
                copyBuffer.data(),
                copyBuffer.size()
            );
    }

    // ----------------------------------------------
    // 7. FECHAMENTO DA ORIGEM E DESTINO
    // ----------------------------------------------

    const bool closeCopySource =
        copySourceFd >= 0 &&
        ::close(copySourceFd) == 0;

    const bool closeCopyTarget =
        copyTargetFd >= 0 &&
        ::close(copyTargetFd) == 0;

    // ----------------------------------------------
    // 8. TAMANHO DA COPIA
    // ----------------------------------------------

    struct stat copiedInfo{};

    const bool copiedSize =
        independentCopy &&
        ::stat(
            fileB.c_str(),
            &copiedInfo
        ) == 0 &&
        copiedInfo.st_size ==
            static_cast<off_t>(sizeof(payload));

    // ----------------------------------------------
    // 9. RENAME
    // ----------------------------------------------

    const bool renameFile =
        independentCopy &&
        ::rename(
            fileB.c_str(),
            fileC.c_str()
        ) == 0;

    const bool oldNameMissing =
        renameFile &&
        ::access(fileB.c_str(), F_OK) == -1 &&
        errno == ENOENT;

    const bool renamedExists =
        renameFile &&
        ::access(fileC.c_str(), R_OK) == 0;

    // ----------------------------------------------
    // 10. ARQUIVO VAZIO
    // ----------------------------------------------

    const int emptyFd = ::open(
        emptyFile.c_str(),
        O_CREAT | O_EXCL | O_WRONLY | O_CLOEXEC,
        S_IRUSR | S_IWUSR
    );

    const bool emptyCreate =
        emptyFd >= 0;

    const bool emptyClose =
        emptyFd >= 0 &&
        ::close(emptyFd) == 0;

    struct stat emptyInfo{};

    const bool emptySize =
        ::stat(
            emptyFile.c_str(),
            &emptyInfo
        ) == 0 &&
        emptyInfo.st_size == 0;

    // ----------------------------------------------
    // 11. LSEEK
    // ----------------------------------------------

    const int seekFd = ::open(
        fileA.c_str(),
        O_RDONLY | O_CLOEXEC
    );

    const bool seekToEnd =
        seekFd >= 0 &&
        ::lseek(
            seekFd,
            0,
            SEEK_END
        ) == static_cast<off_t>(sizeof(payload));

    const bool seekToStart =
        seekFd >= 0 &&
        ::lseek(
            seekFd,
            0,
            SEEK_SET
        ) == 0;

    const bool closeSeek =
        seekFd >= 0 &&
        ::close(seekFd) == 0;

    // ----------------------------------------------
    // 12. GETCWD
    // ----------------------------------------------

    char cwd[PATH_MAX]{};

    const bool getCurrentDirectory =
        ::getcwd(
            cwd,
            sizeof(cwd)
        ) != nullptr &&
        cwd[0] == '/';

    // ----------------------------------------------
    // 13. OPENDIR / READDIR / CLOSEDIR
    // ----------------------------------------------

    DIR* directory =
        ::opendir(guard.path.c_str());

    const bool directoryOpen =
        directory != nullptr;

    bool directoryRead = false;

    if (directory != nullptr) {

        while (dirent* entry = ::readdir(directory)) {

            if (std::strcmp(
                entry->d_name,
                "sample.bin"
            ) == 0) {

                directoryRead = true;
                break;
            }
        }
    }

    const bool directoryClose =
        directory != nullptr &&
        ::closedir(directory) == 0;

    // ----------------------------------------------
    // 14. REJEICAO DE OPERACOES INVALIDAS
    // ----------------------------------------------

    const bool rejectDirectoryAsFile =
        ::unlink(directoryAsFile.c_str()) == -1 &&
        (
            errno == EISDIR ||
            errno == EPERM
        );

    const bool rejectRemoveMissing =
        ::unlink(missing.c_str()) == -1 &&
        errno == ENOENT;

    const bool rejectRenameMissing =
        ::rename(
            missing.c_str(),
            fileB.c_str()
        ) == -1 &&
        errno == ENOENT;

    // ----------------------------------------------
    // 15. OPERACOES REPETIDAS
    // ----------------------------------------------

    int repeatedOperations = 0;

    bool repeatedOperationsOk = true;

    for (int i = 0; i < 10; ++i) {

        const std::string path =
            guard.path +
            "/cycle_" +
            std::to_string(i) +
            ".tmp";

        const int cycleFd = ::open(
            path.c_str(),
            O_CREAT | O_EXCL | O_WRONLY | O_CLOEXEC,
            S_IRUSR | S_IWUSR
        );

        if (cycleFd < 0) {

            repeatedOperationsOk = false;
            continue;
        }

        const unsigned char value =
            static_cast<unsigned char>(i);

        const bool wrote =
            writeAll(
                cycleFd,
                &value,
                1
            );

        const bool closed =
            ::close(cycleFd) == 0;

        const bool removed =
            ::unlink(path.c_str()) == 0;

        if (wrote && closed && removed) {

            ++repeatedOperations;

        } else {

            repeatedOperationsOk = false;
        }
    }

    // ----------------------------------------------
    // 16. REMOCAO DOS ARQUIVOS
    // ----------------------------------------------

    const bool removeRenamed =
        renameFile &&
        ::unlink(fileC.c_str()) == 0;

    const bool removeEmpty =
        emptyCreate &&
        ::unlink(emptyFile.c_str()) == 0;

    const bool removeOriginal =
        ::unlink(fileA.c_str()) == 0;

    // ----------------------------------------------
    // 17. REMOCAO DO SUBDIRETORIO
    // ----------------------------------------------

    const bool removeNested =
        ::rmdir(nested.c_str()) == 0;

    // ----------------------------------------------
    // 18. VALIDACAO DA PASTA ISOLADA
    // ----------------------------------------------

    struct stat finalRootInfo{};

    const bool rootStillPrivate =
        ::lstat(
            guard.path.c_str(),
            &finalRootInfo
        ) == 0 &&
        S_ISDIR(finalRootInfo.st_mode) &&
        !S_ISLNK(finalRootInfo.st_mode);

    // ----------------------------------------------
    // 19. LIMPEZA FINAL
    // ----------------------------------------------

    const bool cleanupOk =
        guard.cleanup();

    // ----------------------------------------------
    // 20. VALIDACAO DOS 43 MICROTESTES
    // ----------------------------------------------

    const bool checks[] = {

        mkdirNested,
        mkdirExistingRejected,

        openCreate,
        writeData,
        closeWrite,

        openRead,
        readData,
        binaryIntegrity,
        closeRead,

        statFile,
        sizeMetadata,
        permissionMetadata,

        accessRead,
        accessWrite,
        accessMissingRejected,

        independentCopy,
        closeCopySource,
        closeCopyTarget,
        copiedSize,

        renameFile,
        oldNameMissing,
        renamedExists,

        emptyCreate,
        emptyClose,
        emptySize,

        seekToEnd,
        seekToStart,
        closeSeek,

        getCurrentDirectory,

        directoryOpen,
        directoryRead,
        directoryClose,

        rejectDirectoryAsFile,
        rejectRemoveMissing,
        rejectRenameMissing,

        repeatedOperationsOk,
        repeatedOperations == 10,

        removeRenamed,
        removeEmpty,
        removeOriginal,

        removeNested,
        rootStillPrivate,
        cleanupOk
    };

    constexpr int totalChecks =
        static_cast<int>(
            sizeof(checks) / sizeof(checks[0])
        );

    int passed = 0;

    for (bool check : checks) {

        if (check) {
            ++passed;
        }
    }

    const bool approved =
        passed == totalChecks;

    // ----------------------------------------------
    // RELATORIO FINAL
    // ----------------------------------------------

    std::ostringstream report;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES FILESYSTEM UCRT\n"
        << "========================================\n"

        << "Criacao de diretorio: "
        << status(mkdirNested) << "\n"

        << "Diretorio ja existente rejeitado: "
        << status(mkdirExistingRejected) << "\n"

        << "Criacao e abertura de arquivo: "
        << status(openCreate) << "\n"

        << "Gravacao binaria: "
        << status(writeData) << "\n"

        << "Fechamento de escrita: "
        << status(closeWrite) << "\n"

        << "Abertura para leitura: "
        << status(openRead) << "\n"

        << "Leitura completa: "
        << status(readData) << "\n"

        << "Integridade binaria: "
        << status(binaryIntegrity) << "\n"

        << "Fechamento de leitura: "
        << status(closeRead) << "\n"

        << "Consulta stat: "
        << status(statFile) << "\n"

        << "Metadados de tamanho: "
        << status(sizeMetadata) << "\n"

        << "Metadados de permissao: "
        << status(permissionMetadata) << "\n"

        << "access leitura: "
        << status(accessRead) << "\n"

        << "access escrita: "
        << status(accessWrite) << "\n"

        << "Arquivo ausente detectado: "
        << status(accessMissingRejected) << "\n"

        << "Copia independente: "
        << status(independentCopy) << "\n"

        << "Fechamento da origem da copia: "
        << status(closeCopySource) << "\n"

        << "Fechamento do destino da copia: "
        << status(closeCopyTarget) << "\n"

        << "Tamanho da copia: "
        << status(copiedSize) << "\n"

        << "Renomeacao: "
        << status(renameFile) << "\n"

        << "Nome antigo removido: "
        << status(oldNameMissing) << "\n"

        << "Arquivo renomeado acessivel: "
        << status(renamedExists) << "\n"

        << "Arquivo vazio: "
        << status(
            emptyCreate &&
            emptyClose &&
            emptySize
        ) << "\n"

        << "lseek fim/inicio: "
        << status(
            seekToEnd &&
            seekToStart
        ) << "\n"

        << "getcwd: "
        << status(getCurrentDirectory) << "\n"

        << "opendir/readdir/closedir: "
        << status(
            directoryOpen &&
            directoryRead &&
            directoryClose
        ) << "\n"

        << "Remocao de diretorio como arquivo rejeitada: "
        << status(rejectDirectoryAsFile) << "\n"

        << "Remocao de arquivo ausente rejeitada: "
        << status(rejectRemoveMissing) << "\n"

        << "Renomeacao de arquivo ausente rejeitada: "
        << status(rejectRenameMissing) << "\n"

        << "Operacoes repetidas: "
        << repeatedOperations
        << "/10 "
        << status(
            repeatedOperationsOk &&
            repeatedOperations == 10
        ) << "\n"

        << "Remocao dos arquivos de teste: "
        << status(
            removeRenamed &&
            removeEmpty &&
            removeOriginal
        ) << "\n"

        << "Remocao do subdiretorio: "
        << status(removeNested) << "\n"

        << "Diretorio isolado validado: "
        << status(rootStillPrivate) << "\n"

        << "Limpeza do diretorio temporario: "
        << status(cleanupOk) << "\n\n"

        << "Microtestes aprovados: "
        << passed
        << "/"
        << totalChecks
        << "\n"

        << "RESULTADO: "
        << (approved ? "APROVADO" : "REPROVADO")
        << "\n"

        << "Escopo: equivalentes POSIX/Bionic executados no Android\n"
        << "UCRT Microsoft: NAO SUBSTITUIDA\n"
        << "IAT do executavel: NAO ALTERADA\n"
        << "Diretorio utilizado: cache privado do aplicativo\n"
        << "Arquivos do usuario: NAO ACESSADOS\n"
        << "Diretorio temporario: limpeza verificada\n"
        << "Execucao do jogo: NAO\n";

    return report.str();
}

} // namespace

// ==================================================
// JNI: TESTE FILESYSTEM
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtFilesystemFunctionsReport(
    JNIEnv* env,
    jobject,
    jstring cacheDirectory
) {

    if (cacheDirectory == nullptr) {

        return env->NewStringUTF(
            "ERRO: diretorio privado de cache nao informado.\n"
            "RESULTADO: REPROVADO"
        );
    }

    const char* chars =
        env->GetStringUTFChars(
            cacheDirectory,
            nullptr
        );

    if (chars == nullptr) {
        return nullptr;
    }

    std::string path;
    std::string report;

    try {

        path.assign(chars);

        report = runFilesystemTest(path);

    } catch (const std::exception&) {

        report =
            "PES 2019 NATIVE\n"
            "TESTE DAS FUNCOES FILESYSTEM UCRT\n"
            "========================================\n"
            "ERRO: excecao durante o teste de filesystem.\n"
            "RESULTADO: REPROVADO\n";

    } catch (...) {

        report =
            "PES 2019 NATIVE\n"
            "TESTE DAS FUNCOES FILESYSTEM UCRT\n"
            "========================================\n"
            "ERRO: falha inesperada no teste de filesystem.\n"
            "RESULTADO: REPROVADO\n";
    }

    env->ReleaseStringUTFChars(
        cacheDirectory,
        chars
    );

    return env->NewStringUTF(
        report.c_str()
    );
}
