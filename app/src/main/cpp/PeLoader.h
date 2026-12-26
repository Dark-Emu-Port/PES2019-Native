#pragma once

#include <cstddef>
#include <string>

// Compatibilidade com o teste antigo por ByteArray.
std::string testPeLoad(
    const unsigned char* file,
    std::size_t size
);

// Novo teste por descritor de arquivo Android.
// O descritor pertence ao chamador e não será fechado aqui.
std::string testPeLoadFd(int fd);
