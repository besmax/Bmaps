/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/mir.h>

int main(void) {
    mir_session *session = NULL;
    if (mir_abi_version() != MIR_ABI_VERSION ||
        mir_session_create(MIR_ABI_VERSION, &session) != MIR_OK) {
        return 1;
    }
    return mir_session_destroy(&session) != MIR_OK || session != NULL;
}
