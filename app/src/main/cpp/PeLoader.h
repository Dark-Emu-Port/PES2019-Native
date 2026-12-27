#pragma once
#include <cstddef>
#include <string>
std::string testPeLoad(const unsigned char* file, std::size_t size);
std::string testPeLoadFd(int fd);
