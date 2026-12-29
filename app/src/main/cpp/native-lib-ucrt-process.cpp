#include <jni.h>

#include <unistd.h>
#include <sstream>
#include <string>

// ==================================================
// PES 2019 NATIVE
// TESTE DE COMPATIBILIDADE PROCESS UCRT
//
// Teste seguro:
// _getpid - equivalente Android: getpid()
//
// Funções não executadas:
// system, abort, exit, _exit,
// _spawn*, _exec*
//
// Biblioteca utilizada: Android Bionic
// ==================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtProcessFunctionsReport(
        JNIEnv* env,
        jobject /* thiz */) {

    std::ostringstream report;

    int approved = 0;
    int failed = 0;
    int total = 0;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES DE PROCESSO UCRT\n"
        << "========================================\n";

    // ==================================================
    // _getpid
    // ==================================================

    total++;

    pid_t processId = getpid();

    if (processId > 0) {
        report << "_getpid: OK\n";
        approved++;
    } else {
        report << "_getpid: FALHOU\n";
        failed++;
    }

    // ==================================================
    // FUNCOES QUE NAO DEVEM SER EXECUTADAS NO TESTE
    // ==================================================

    report << "\n";
    report << "Funcoes nao executadas por seguranca:\n";
    report << "system: NAO TESTADA\n";
    report << "abort: NAO TESTADA\n";
    report << "exit: NAO TESTADA\n";
    report << "_exit: NAO TESTADA\n";
    report << "_spawn*: NAO TESTADA\n";
    report << "_exec*: NAO TESTADA\n";

    // ==================================================
    // IDENTIFICACAO DO PROCESSO
    // ==================================================

    report << "\n";
    report << "Identificador do processo: "
           << static_cast<long long>(processId)
           << "\n";

    // ==================================================
    // RESULTADO
    // ==================================================

    report << "\n";
    report << "Funcoes verificadas: " << total << "\n";
    report << "Aprovadas: " << approved << "\n";
    report << "Falhas: " << failed << "\n";

    report << "========================================\n";

    if (failed == 0) {
        report << "RESULTADO: APROVADO\n";
    } else {
        report << "RESULTADO: REPROVADO\n";
    }

    report << "\n";
    report << "Biblioteca utilizada: Android Bionic\n";
    report << "Microsoft UCRT substituida: NAO\n";
    report << "IAT do executavel alterada: NAO\n";
    report << "Executavel PES 2019 executado: NAO\n";

    std::string result = report.str();

    return env->NewStringUTF(result.c_str());
}
