#pragma once

#include <cstdint>
#include <string>

namespace aeix {
std::string ReadUserDictionary(uintptr_t session_id);
void WriteUserDictionary(uintptr_t session_id, uint64_t tick, const std::string& changes);
}
