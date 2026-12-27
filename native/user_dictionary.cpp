#include "user_dictionary.h"

#include <memory>
#include <sstream>
#include <stdexcept>
#include <rime_api.h>
#include <rime/dict/dictionary.h>
#include <rime/dict/level_db.h>
#include <rime/dict/user_dictionary.h>
#include <rime/service.h>
#include <rime/ticket.h>

namespace aeix {
namespace {
struct DictionaryAccess {
    std::unique_ptr<rime::UserDictionary> dictionary;
    rime::LevelDb* database;
    rime::Ticket ticket;

    explicit DictionaryAccess(uintptr_t session_id) {
        auto session = rime::Service::instance().GetSession(session_id);
        auto component = rime::UserDictionary::Require("user_dictionary");
        if (!session || !session->schema() || !component)
            throw std::runtime_error("Rime session unavailable");
        ticket = rime::Ticket(session->schema(), "translator");
        dictionary.reset(component->Create(ticket));
        if (!dictionary || dictionary->name() != "pinyin_simp" || !dictionary->Load())
            throw std::runtime_error("User dictionary unavailable");
        database = dynamic_cast<rime::LevelDb*>(dictionary->managed_db());
        if (!database || database->readonly() ||
            (database->in_transaction() && !dictionary->CommitPendingTransaction()))
            throw std::runtime_error("Cannot flush user dictionary");
    }
};

rime::Syllabary Syllables(const rime::Ticket& ticket) {
    auto component = rime::Dictionary::Require("dictionary");
    std::unique_ptr<rime::Dictionary> dictionary(component ? component->Create(ticket) : nullptr);
    rime::Syllabary syllables;
    if (!dictionary || (!dictionary->loaded() && !dictionary->Load()) ||
        !dictionary->primary_table() || !dictionary->primary_table()->GetSyllabary(&syllables))
        throw std::runtime_error("Pinyin table unavailable");
    return syllables;
}
}

std::string ReadUserDictionary(uintptr_t session_id) {
    DictionaryAccess access(session_id);
    auto cursor = access.database->QueryAll();
    auto level_cursor = dynamic_cast<rime::LevelDbAccessor*>(cursor.get());
    if (!level_cursor) throw std::runtime_error("Cannot read dictionary");
    std::string result = std::to_string(access.dictionary->tick()) + "\n";
    std::string key, value;
    size_t count = 0;
    while (cursor->GetNextRecord(&key, &value)) {
        if (++count > 50000 || result.size() + key.size() + value.size() + 2 > 8 * 1024 * 1024)
            throw std::runtime_error("User dictionary too large");
        result.append(key).append("\t").append(value).append("\n");
    }
    if (!level_cursor->ok()) throw std::runtime_error("Incomplete dictionary read");
    return result;
}

void WriteUserDictionary(uintptr_t session_id, uint64_t tick, const std::string& changes) {
    DictionaryAccess access(session_id);
    auto database = access.database;
    const auto syllables = Syllables(access.ticket);
    if (!database->BeginTransaction()) throw std::runtime_error("Cannot begin dictionary update");
    try {
        std::istringstream input(changes);
        std::string line;
        while (std::getline(input, line)) {
            const auto code_end = line.find('\t');
            const auto value_start = line.rfind('\t');
            if (code_end == 0 || code_end == std::string::npos || line[code_end - 1] != ' ' ||
                value_start <= code_end + 1 || line.front() < 'a' || line.front() > 'z')
                throw std::runtime_error("Invalid dictionary key");
            const auto key = line.substr(0, value_start);
            if (value_start + 1 == line.size()) {
                if (!database->Erase(key)) throw std::runtime_error("Cannot delete dictionary entry");
                continue;
            }
            std::istringstream code(line.substr(0, code_end));
            std::string syllable;
            while (code >> syllable) {
                if (!syllables.count(syllable)) throw std::invalid_argument("Unknown pinyin syllable");
            }
            if (!database->Update(key, line.substr(value_start + 1)))
                throw std::runtime_error("Cannot update dictionary entry");
        }
        if (!input.eof() || !database->MetaUpdate("/tick", std::to_string(tick)) ||
            !database->CommitTransaction()) throw std::runtime_error("Cannot save dictionary");
    } catch (...) {
        database->AbortTransaction();
        throw;
    }
    access.dictionary->InvalidateAfterWrite(tick);
}
}
