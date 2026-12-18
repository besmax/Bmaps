/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/core/session.hpp>

#include <cstdlib>
#include <exception>
#include <memory>
#include <string_view>

namespace {

struct CancellationFailure {};

struct Resource : mir::Session::Resource {
    void initialize() override {}
};

bool sourceReleased = false;

struct Source final : Resource {
    ~Source() override { sourceReleased = true; }
};

void onTerminate() noexcept {
    const auto failure = std::current_exception();
    if (failure && !sourceReleased) {
        try {
            std::rethrow_exception(failure);
        } catch (const CancellationFailure&) {
            std::_Exit(EXIT_SUCCESS);
        } catch (...) {}
    }
    std::_Exit(EXIT_FAILURE);
}

} // namespace

int main(int argc, char** argv) {
    if (argc != 2) return EXIT_FAILURE;
    const std::string_view action = argv[1];
    mir::Session session(std::make_unique<Source>(), 1);
    session.attach(std::make_unique<Resource>());
    auto read = session.beginRead(session.work(), [] { throw CancellationFailure{}; });
    std::set_terminate(onTerminate);

    // Catch here so an exception escaping the API cannot pass as contract enforcement.
    try {
        if (action == "close") session.close();
        else if (action == "detach") session.detach(session.work());
        else if (action == "revision") session.setRevision(2);
        else if (action == "cancel") read.cancel();
    } catch (...) {
        return EXIT_FAILURE;
    }
    return EXIT_FAILURE;
}
