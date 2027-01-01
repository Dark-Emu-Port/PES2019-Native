#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdio>
#include <cstring>
#include <limits>
#include <string>
#include <vector>
#include <cstdlib>

namespace {

constexpr int EXPECTED_TESTS = 29;

int passed = 0;
int failed = 0;

void check(
    const char* name,
    bool condition,
    std::string& details
) {
    if (condition) {
        ++passed;
        details += std::string(name) + ": OK\n";
    } else {
        ++failed;
        details += std::string(name) + ": FALHOU\n";
    }
}

int compareInt(const void* a, const void* b) {
    const int x = *static_cast<const int*>(a);
    const int y = *static_cast<const int*>(b);

    return (x > y) - (x < y);
}

int compareDescending(const void* a, const void* b) {
    const int x = *static_cast<const int*>(a);
    const int y = *static_cast<const int*>(b);

    return (x < y) - (x > y);
}

struct Record {
    int id;
    int score;
};

int compareRecord(const void* a, const void* b) {
    const auto* x = static_cast<const Record*>(a);
    const auto* y = static_cast<const Record*>(b);

    return (x->id > y->id) - (x->id < y->id);
}

int compareFloat(const void* a, const void* b) {
    const float x = *static_cast<const float*>(a);
    const float y = *static_cast<const float*>(b);

    return (x > y) - (x < y);
}

bool sortedAscending(
    const int* values,
    size_t count
) {
    for (size_t i = 1; i < count; ++i) {
        if (values[i - 1] > values[i]) {
            return false;
        }
    }

    return true;
}

bool sortedDescending(
    const int* values,
    size_t count
) {
    for (size_t i = 1; i < count; ++i) {
        if (values[i - 1] < values[i]) {
            return false;
        }
    }

    return true;
}

} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtSearchSortFunctionsReport(
    JNIEnv* env,
    jobject
) {

    // Reinicialização para cada execução.
    passed = 0;
    failed = 0;

    std::string details;

    // ==================================================
    // 01 - Ordenação crescente
    // ==================================================

    {
        int values[] = {9, 2, 7, 1, 5};

        qsort(values, 5, sizeof(int), compareInt);

        check(
            "01 Ordenacao crescente",
            sortedAscending(values, 5),
            details
        );
    }

    // ==================================================
    // 02 - Ordenação decrescente
    // ==================================================

    {
        int values[] = {1, 8, 3, 9, 2};

        qsort(values, 5, sizeof(int), compareDescending);

        check(
            "02 Ordenacao decrescente",
            sortedDescending(values, 5),
            details
        );
    }

    // ==================================================
    // 03 - Elementos duplicados
    // ==================================================

    {
        int values[] = {4, 2, 4, 1, 2, 4};

        qsort(values, 6, sizeof(int), compareInt);

        check(
            "03 Elementos duplicados",
            sortedAscending(values, 6) &&
            values[0] == 1 &&
            values[5] == 4,
            details
        );
    }

    // ==================================================
    // 04 - Array unitário
    // ==================================================

    {
        int values[] = {42};

        qsort(values, 1, sizeof(int), compareInt);

        check(
            "04 Array unitario",
            values[0] == 42,
            details
        );
    }

    // ==================================================
    // 05 - Array vazio
    // ==================================================

    {
        int value = 10;

        qsort(&value, 0, sizeof(int), compareInt);

        check(
            "05 Array vazio",
            value == 10,
            details
        );
    }

    // ==================================================
    // 06 - Negativos, zero e positivos
    // ==================================================

    {
        int values[] = {0, -8, 7, -2, 3};

        qsort(values, 5, sizeof(int), compareInt);

        check(
            "06 Valores negativos e positivos",
            sortedAscending(values, 5) &&
            values[0] == -8 &&
            values[2] == 0 &&
            values[4] == 7,
            details
        );
    }

    // ==================================================
    // 07 - Busca primeiro elemento
    // ==================================================

    {
        int values[] = {1, 3, 5, 7, 9};
        int key = 1;

        void* result = bsearch(
            &key,
            values,
            5,
            sizeof(int),
            compareInt
        );

        check(
            "07 Busca primeiro elemento",
            result != nullptr &&
            *static_cast<int*>(result) == 1,
            details
        );
    }

    // ==================================================
    // 08 - Busca elemento intermediário
    // ==================================================

    {
        int values[] = {1, 3, 5, 7, 9};
        int key = 5;

        void* result = bsearch(
            &key,
            values,
            5,
            sizeof(int),
            compareInt
        );

        check(
            "08 Busca elemento intermediario",
            result != nullptr &&
            *static_cast<int*>(result) == 5,
            details
        );
    }

    // ==================================================
    // 09 - Busca último elemento
    // ==================================================

    {
        int values[] = {1, 3, 5, 7, 9};
        int key = 9;

        void* result = bsearch(
            &key,
            values,
            5,
            sizeof(int),
            compareInt
        );

        check(
            "09 Busca ultimo elemento",
            result != nullptr &&
            *static_cast<int*>(result) == 9,
            details
        );
    }

    // ==================================================
    // 10 - Busca inexistente
    // ==================================================

    {
        int values[] = {1, 3, 5, 7, 9};
        int key = 4;

        void* result = bsearch(
            &key,
            values,
            5,
            sizeof(int),
            compareInt
        );

        check(
            "10 Busca inexistente",
            result == nullptr,
            details
        );
    }

    // ==================================================
    // 11 - Busca array unitário
    // ==================================================

    {
        int values[] = {11};
        int key = 11;

        void* result = bsearch(
            &key,
            values,
            1,
            sizeof(int),
            compareInt
        );

        check(
            "11 Busca array unitario",
            result != nullptr &&
            *static_cast<int*>(result) == 11,
            details
        );
    }

    // ==================================================
    // 12 - Busca array vazio
    // ==================================================

    {
        int value = 10;
        int key = 10;

        void* result = bsearch(
            &key,
            &value,
            0,
            sizeof(int),
            compareInt
        );

        check(
            "12 Busca array vazio",
            result == nullptr,
            details
        );
    }

    // ==================================================
    // 13 - Pesquisa valor negativo
    // ==================================================

    {
        int values[] = {-9, -5, -1, 0, 4};
        int key = -5;

        void* result = bsearch(
            &key,
            values,
            5,
            sizeof(int),
            compareInt
        );

        check(
            "13 Busca valor negativo",
            result != nullptr &&
            *static_cast<int*>(result) == -5,
            details
        );
    }

    // ==================================================
    // 14 - Ordenação de floats
    // ==================================================

    {
        float values[] = {
            3.5f, -2.0f, 8.1f, 0.0f
        };

        qsort(
            values,
            4,
            sizeof(float),
            compareFloat
        );

        check(
            "14 Ordenacao float",
            values[0] == -2.0f &&
            values[1] == 0.0f &&
            values[2] == 3.5f &&
            values[3] == 8.1f,
            details
        );
    }

    // ==================================================
    // 15 - Pesquisa de float
    // ==================================================

    {
        float values[] = {
            -2.0f, 0.0f, 3.5f, 8.1f
        };

        float key = 3.5f;

        void* result = bsearch(
            &key,
            values,
            4,
            sizeof(float),
            compareFloat
        );

        check(
            "15 Busca float",
            result != nullptr &&
            *static_cast<float*>(result) == 3.5f,
            details
        );
    }

    // ==================================================
    // 16 - Ordenação de estruturas
    // ==================================================

    {
        Record values[] = {
            {30, 1},
            {10, 2},
            {20, 3}
        };

        qsort(
            values,
            3,
            sizeof(Record),
            compareRecord
        );

        check(
            "16 Ordenacao de estruturas",
            values[0].id == 10 &&
            values[1].id == 20 &&
            values[2].id == 30,
            details
        );
    }

    // ==================================================
    // 17 - Busca de estrutura
    // ==================================================

    {
        Record values[] = {
            {10, 2},
            {20, 3},
            {30, 1}
        };

        Record key = {20, 0};

        void* result = bsearch(
            &key,
            values,
            3,
            sizeof(Record),
            compareRecord
        );

        check(
            "17 Busca estrutura",
            result != nullptr &&
            static_cast<Record*>(result)->id == 20,
            details
        );
    }

    // ==================================================
    // 18 - Array tamanho dois
    // ==================================================

    {
        int values[] = {9, 1};

        qsort(values, 2, sizeof(int), compareInt);

        check(
            "18 Array tamanho dois",
            values[0] == 1 &&
            values[1] == 9,
            details
        );
    }

    // ==================================================
    // 19 - Array já ordenado
    // ==================================================

    {
        int values[] = {1, 2, 3, 4, 5};

        qsort(values, 5, sizeof(int), compareInt);

        check(
            "19 Array ja ordenado",
            sortedAscending(values, 5),
            details
        );
    }

    // ==================================================
    // 20 - Array em ordem inversa
    // ==================================================

    {
        int values[] = {5, 4, 3, 2, 1};

        qsort(values, 5, sizeof(int), compareInt);

        check(
            "20 Array ordem inversa",
            sortedAscending(values, 5),
            details
        );
    }

    // ==================================================
    // 21 - Integridade da quantidade
    // ==================================================

    {
        int values[] = {5, 1, 4, 2, 3};

        qsort(values, 5, sizeof(int), compareInt);

        int sum = 0;

        for (int value : values) {
            sum += value;
        }

        check(
            "21 Integridade da quantidade",
            sum == 15,
            details
        );
    }

    // ==================================================
    // 22 - Preservação dos extremos
    // ==================================================

    {
        int values[] = {
            100, -100, 50, -50, 0
        };

        qsort(values, 5, sizeof(int), compareInt);

        check(
            "22 Preservacao dos extremos",
            values[0] == -100 &&
            values[4] == 100,
            details
        );
    }

    // ==================================================
    // 23 - Comparador igualdade
    // ==================================================

    {
        int a = 7;
        int b = 7;

        check(
            "23 Comparador igualdade",
            compareInt(&a, &b) == 0,
            details
        );
    }

    // ==================================================
    // 24 - Comparador menor
    // ==================================================

    {
        int a = 2;
        int b = 9;

        check(
            "24 Comparador menor",
            compareInt(&a, &b) < 0,
            details
        );
    }

    // ==================================================
    // 25 - Comparador maior
    // ==================================================

    {
        int a = 9;
        int b = 2;

        check(
            "25 Comparador maior",
            compareInt(&a, &b) > 0,
            details
        );
    }

    // ==================================================
    // 26 - Busca com duplicados
    // ==================================================

    {
        int values[] = {
            2, 2, 2, 5, 5, 8
        };

        int key = 5;

        void* result = bsearch(
            &key,
            values,
            6,
            sizeof(int),
            compareInt
        );

        check(
            "26 Busca com duplicados",
            result != nullptr &&
            *static_cast<int*>(result) == 5,
            details
        );
    }

    // ==================================================
    // 27 - Array de 1024 elementos
    // ==================================================

    {
        std::vector<int> values(1024);

        for (size_t i = 0; i < values.size(); ++i) {
            values[i] = static_cast<int>(
                (values.size() - i) % 127
            );
        }

        qsort(
            values.data(),
            values.size(),
            sizeof(int),
            compareInt
        );

        check(
            "27 Array de 1024 elementos",
            sortedAscending(
                values.data(),
                values.size()
            ),
            details
        );
    }

    // ==================================================
    // 28 - Busca array de 1024 elementos
    // ==================================================

    {
        std::vector<int> values(1024);

        for (size_t i = 0; i < values.size(); ++i) {
            values[i] = static_cast<int>(i);
        }

        int key = 777;

        void* result = bsearch(
            &key,
            values.data(),
            values.size(),
            sizeof(int),
            compareInt
        );

        check(
            "28 Busca array de 1024 elementos",
            result != nullptr &&
            *static_cast<int*>(result) == 777,
            details
        );
    }

    // ==================================================
    // 29 - Integridade ordenação e pesquisa
    // ==================================================

    {
        int values[] = {
            8, 3, 6, 1, 9, 2
        };

        qsort(
            values,
            6,
            sizeof(int),
            compareInt
        );

        int key = 6;

        void* result = bsearch(
            &key,
            values,
            6,
            sizeof(int),
            compareInt
        );

        check(
            "29 Integridade ordenacao e busca",
            sortedAscending(values, 6) &&
            result != nullptr &&
            *static_cast<int*>(result) == 6,
            details
        );
    }

    // ==================================================
    // GERAÇÃO DO RELATÓRIO
    // ==================================================

    const int executed = passed + failed;

    const bool approved =
        passed == EXPECTED_TESTS &&
        failed == 0 &&
        executed == EXPECTED_TESTS;

    const char* result =
        approved ? "APROVADO" : "REPROVADO";

    char report[8192];

    std::snprintf(
        report,
        sizeof(report),

        "PES 2019 NATIVE\n"
        "TESTE DAS FUNCOES SEARCH / SORT UCRT\n\n"

        "Ambiente: Android NDK / Bionic / ARM64\n"
        "APIs exercitadas: qsort(), bsearch()\n"
        "Implementacao exercitada: biblioteca C Bionic\n"
        "Microsoft UCRT real: NAO VERIFICADA\n\n"

        "Detalhes dos testes:\n"
        "%s\n"

        "Microtestes executados: %d/%d\n"
        "Microtestes aprovados: %d/%d\n"
        "Falhas: %d\n\n"

        "IAT alterada: NAO\n"
        "Executavel PES 2019 iniciado: NAO\n\n"

        "RESULTADO: %s",

        details.c_str(),

        executed,
        EXPECTED_TESTS,

        passed,
        EXPECTED_TESTS,

        failed,

        result
    );

    return env->NewStringUTF(report);
}
