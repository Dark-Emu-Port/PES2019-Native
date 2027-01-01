#include <jni.h>

#include <exception>
#include <new>
#include <stdexcept>
#include <sstream>
#include <string>
#include <mutex>

namespace {

std::mutex runtimeTestMutex;

void testTerminateHandler() noexcept {
    // Handler de teste. Nunca será invocado.
}

void testNewHandler() {
    // Handler de teste. Nunca será invocado.
}

class RuntimeHandlerGuard {
public:
    RuntimeHandlerGuard()
        : oldTerminate_(std::get_terminate()),
          oldNew_(std::get_new_handler()) {
    }

    ~RuntimeHandlerGuard() {
        std::set_terminate(oldTerminate_);
        std::set_new_handler(oldNew_);
    }

    RuntimeHandlerGuard(const RuntimeHandlerGuard&) = delete;
    RuntimeHandlerGuard& operator=(const RuntimeHandlerGuard&) = delete;

private:
    std::terminate_handler oldTerminate_;
    std::new_handler oldNew_;
};

} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtRuntimeFunctionsReport(
        JNIEnv* env,
        jobject /* thiz */) {

    std::lock_guard<std::mutex> lock(runtimeTestMutex);

    int approved = 0;
    int failed = 0;
    constexpr int total = 10;

    std::ostringstream report;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES RUNTIME UCRT\n"
        << "========================================\n"
        << "Ambiente: Android NDK / ARM64\n"
        << "Runtime exercitado: Android C++ Runtime\n"
        << "Microsoft UCRT real: NAO VERIFICADA\n\n";

    auto test = [&](const char* name, bool result) {
        report << name << ": "
               << (result ? "OK" : "FALHOU") << "\n";

        if (result) {
            ++approved;
        } else {
            ++failed;
        }
    };

    try {
        // 01 - Estado inicial de exceções não tratadas.
        test(
            "01 uncaught_exceptions inicial",
            std::uncaught_exceptions() == 0
        );

        // 02 - exception_ptr inicialmente vazio.
        std::exception_ptr emptyException;
        test(
            "02 exception_ptr vazio",
            emptyException == nullptr
        );

        // 03 - current_exception fora de catch.
        test(
            "03 current_exception fora de catch",
            std::current_exception() == nullptr
        );

        // 04 - Captura de exceção.
        std::exception_ptr captured;

        try {
            throw std::runtime_error("PES Native runtime test");
        } catch (...) {
            captured = std::current_exception();
        }

        test(
            "04 captura de excecao",
            captured != nullptr
        );

        // 05 - Repropagação e captura da exceção.
        bool rethrowPassed = false;

        try {
            std::rethrow_exception(captured);
        } catch (const std::runtime_error& error) {
            rethrowPassed =
                std::string(error.what()) ==
                "PES Native runtime test";
        } catch (...) {
            rethrowPassed = false;
        }

        test(
            "05 rethrow_exception",
            rethrowPassed
        );

        // 06 - Construção de exception_ptr.
        std::exception_ptr generated =
            std::make_exception_ptr(
                std::runtime_error("generated")
            );

        test(
            "06 make_exception_ptr",
            generated != nullptr
        );

        // 07 e 08 - Manipulação segura do terminate handler.
        {
            RuntimeHandlerGuard guard;

            const auto original = std::get_terminate();

            const auto previous =
                std::set_terminate(testTerminateHandler);

            const bool installed =
                std::get_terminate() == testTerminateHandler;

            const bool previousValid =
                previous == original;

            test(
                "07 set_terminate",
                installed
            );

            test(
                "08 terminate handler anterior",
                previousValid
            );
        }

        // 09 e 10 - Manipulação segura do new handler.
        {
            RuntimeHandlerGuard guard;

            const auto original = std::get_new_handler();

            const auto previous =
                std::set_new_handler(testNewHandler);

            const bool installed =
                std::get_new_handler() == testNewHandler;

            const bool previousValid =
                previous == original;

            test(
                "09 set_new_handler",
                installed
            );

            test(
                "10 new handler anterior",
                previousValid
            );
        }

    } catch (...) {
        report
            << "ERRO INTERNO: excecao inesperada durante os testes\n";

        ++failed;
    }

    report
        << "\nMicrotestes executados: "
        << total << "/" << total << "\n"
        << "Microtestes aprovados: "
        << approved << "\n"
        << "Falhas: "
        << failed << "\n";

    report
        << "\nFuncoes nao executadas por seguranca:\n"
        << "abort: NAO EXECUTADA\n"
        << "exit: NAO EXECUTADA\n"
        << "_exit: NAO EXECUTADA\n"
        << "_initterm: NAO EXECUTADA\n"
        << "_invoke_watson: NAO EXECUTADA\n"
        << "_invalid_parameter_noinfo_noreturn: NAO EXECUTADA\n";

    report
        << "\nMicrosoft UCRT real: NAO VERIFICADA\n"
        << "Runtime Android C++: EXERCITADO\n"
        << "IAT do executavel alterada: NAO\n"
        << "Executavel PES 2019 iniciado: NAO\n";

    report
        << "\nRESULTADO: "
        << (failed == 0 && approved == total
                ? "APROVADO"
                : "REPROVADO")
        << "\n";

    return env->NewStringUTF(report.str().c_str());
}
