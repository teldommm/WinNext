#pragma once

#include <algorithm>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

namespace winlite {

// Ordered key=value environment entries shared by the core launch and graphics rules.
// A missing key and a key with an empty value remain distinguishable.
class Entries {
    std::vector<std::pair<std::string, std::string>> values;

    auto find(std::string_view name) {
        return std::ranges::find_if(values, [name](const auto& entry) {
            return entry.first == name;
        });
    }

public:
    const auto& items() const { return values; }

    std::string_view get(std::string_view name) {
        auto entry = find(name);
        return entry == values.end() ? std::string_view{} : std::string_view(entry->second);
    }

    std::string_view get(std::string_view name) const {
        auto entry = std::ranges::find_if(values, [name](const auto& entry) {
            return entry.first == name;
        });
        return entry == values.end() ? std::string_view{} : std::string_view(entry->second);
    }

    bool has(std::string_view name) const {
        return std::ranges::any_of(values, [name](const auto& entry) {
            return entry.first == name;
        });
    }

    void put(std::string_view name, std::string_view value) {
        auto entry = find(name);
        if (entry == values.end()) values.emplace_back(name, value);
        else entry->second = value;
    }

    void setDefault(std::string_view name, std::string_view value) {
        if (find(name) == values.end()) values.emplace_back(name, value);
    }

    void erase(std::string_view name) {
        auto entry = find(name);
        if (entry != values.end()) values.erase(entry);
    }

    void overlay(const Entries& source) {
        for (const auto& [name, value] : source.values) put(name, value);
    }
};

} // namespace winlite
