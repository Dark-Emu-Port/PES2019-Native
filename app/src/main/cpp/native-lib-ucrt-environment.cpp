#include <jni.h>

#include <cstdlib>
#include <string>
#include <sstream>
#include <mutex>
#include <unistd.h>

// ==================================================
// PES 2019 NATIVE
// TESTE DAS FUNCOES DE AMBIENTE UCRT
//
// Funcoes testadas:
// getenv
// setenv
// unsetenv
// putenv
//
// Implementacao de teste baseada no Android Bionic.
// Nao substitui a Microsoft UCRT.
// ==================================================

namespace {

std::mutex environmentMutex;

// ==================================================
// COMPARACAO DE VARIAVEL DE AMBIENTE
// ==================================================

bool environmentEquals(
    const char* name,
    const char* expected
) {
    const char* value = std::getenv(name);

    if (value == nullptr || expected == nullptr) {
        return false;
    }

    return std::string(value) == expected;
}

// ==================================================
// FUNCAO JNI
// ==================================================

} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtEnvironmentFunctionsReport(
    JNIEnv* env,
    jobject /* thiz */
) {

    std::lock_guard<std::mutex> lock(environmentMutex);

    std::ostringstream report;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES DE AMBIENTE UCRT\n"
        << "========================================\n";

    int approved = 0;
    int failed = 0;

    auto record = [&](const char* name, bool success) {

        report << name << ": "
               << (success ? "OK" : "FALHOU")
               << "\n";

        if (success) {
            approved++;
        } else {
            failed++;
        }
    };

    // ==================================================
    // NOME EXCLUSIVO PARA O TESTE
    // ==================================================

    const std::string variableName =
        "PES2019_NATIVE_ENV_TEST_" +
        std::to_string(static_cast<long long>(getpid()));

    const std::string initialValue = "initial_value";
    const std::string setValue = "setenv_value";
    const std::string putValue = "putenv_value";

    // Remove qualquer valor deixado por uma execucao anterior.
    unsetenv(variableName.c_str());

    // ==================================================
    // TESTE 1: GETENV
    // ==================================================

    bool getenvOk = false;

    // Primeiro verifica se a variavel ainda nao existe.
    const char* initialLookup =
        std::getenv(variableName.c_str());

    if (initialLookup == nullptr) {

        // Cria a variavel para testar a consulta.
        if (setenv(
                variableName.c_str(),
                initialValue.c_str(),
                1
            ) == 0) {

            getenvOk = environmentEquals(
                variableName.c_str(),
                initialValue.c_str()
            );
        }
    }

    record("getenv", getenvOk);

    // ==================================================
    // TESTE 2: SETENV
    // ==================================================

    bool setenvOk = false;

    if (setenv(
            variableName.c_str(),
            setValue.c_str(),
            1
        ) == 0) {

        setenvOk = environmentEquals(
            variableName.c_str(),
            setValue.c_str()
        );
    }

    record("setenv", setenvOk);

    // ==================================================
    // TESTE 3: UNSETENV
    // ==================================================

    bool unsetenvOk = false;

    if (setenv(
            variableName.c_str(),
            "temporary_value",
            1
        ) == 0) {

        if (unsetenv(variableName.c_str()) == 0) {

            unsetenvOk =
                std::getenv(variableName.c_str()) == nullptr;
        }
    }

    record("unsetenv", unsetenvOk);

    // ==================================================
    // TESTE 4: PUTENV
    // ==================================================

    bool putenvOk = false;

    // putenv pode manter uma referencia ao buffer recebido.
    // Por isso, a string permanece viva ate unsetenv.
    std::string putenvEntry =
        variableName + "=" + putValue;

    if (::putenv(putenvEntry.data()) == 0) {

        putenvOk = environmentEquals(
            variableName.c_str(),
            putValue.c_str()
        );
    }

    record("putenv", putenvOk);

    // ==================================================
    // LIMPEZA
    // ==================================================

    // Remove a variavel antes de liberar putenvEntry.
    const int cleanupResult =
        unsetenv(variableName.c_str());

    const bool cleanupOk =
        cleanupResult == 0 &&
        std::getenv(variableName.c_str()) == nullptr;

    report
        << "\n"
        << "Limpeza da variavel de teste: "
        << (cleanupOk ? "OK" : "FALHOU")
        << "\n";

    // ==================================================
    // RESULTADO
    // ==================================================

    report
        << "\n"
        << "Funcoes verificadas: 4\n"
        << "Aprovadas: " << approved << "\n"
        << "Falhas: " << failed << "\n"
        << "========================================\n"
        << "RESULTADO: "
        << (
            approved == 4 && failed == 0 && cleanupOk
                ? "APROVADO"
                : "REPROVADO"
        )
        << "\n\n"
        << "Biblioteca utilizada: Android Bionic\n"
        << "Microsoft UCRT substituida: NAO\n"
        << "IAT do executavel alterada: NAO\n"
        << "Executavel PES 2019 executado: NAO\n";

    return env->NewStringUTF(report.str().c_str());
}
