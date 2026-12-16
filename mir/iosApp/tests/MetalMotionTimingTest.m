/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "../MetalMotionRun.h"
#import <assert.h>

static MetalMotionLayer *layer;
static MetalMotionTicket *ticket;
static uint64_t serial;

int mir_bgfx_start(int backend, void *window, int width, int height, uint64_t *out) {
    assert(window == (__bridge void *)layer && backend == MIR_BGFX_METAL && width && height);
    *out = ++serial;
    return 0;
}

int mir_bgfx_resize(uint64_t owner, uint64_t generation, int width, int height, uint64_t *out) {
    assert(owner && generation && width && height && out);
    abort();
}

int mir_bgfx_frame(uint64_t owner, const mir_bgfx_plan *plan, size_t count) {
    assert(owner && plan->generation && count == 1);
    ticket = layer.submission;
    [ticket.evidence recordWidth:200 height:100 matchesLayer:YES];
    return 0;
}

int mir_raster_sample(uint64_t owner, const mir_bgfx_plan *plan) {
    return mir_bgfx_frame(owner, plan, 1);
}

int mir_marker_sample(uint64_t owner, const mir_bgfx_plan *plan, int mode) {
    assert(mode == 2);
    return mir_bgfx_frame(owner, plan, 1);
}

int mir_bgfx_stop(uint64_t owner) {
    assert(owner);
    return 0;
}

int main(void) {
    @autoreleasepool {
        layer = [MetalMotionLayer layer];
        MetalMotionRun *run = [MetalMotionRun new];
        CGSize size = CGSizeMake(200, 100);
        MirMotionSample paused = {200, 100, 11, 1000000000, -4, 0, 1, 0, NO};
        assert([run update:layer pixels:size]);
        assert([run submit:paused generation:run.generation]);
        assert([[ticket presentationLog:1.012] containsString:@"latencyNanos=12000000"]);
        MetalMotionTicket *retired = ticket;
        [run stop];
        assert([run update:layer pixels:size]);
        assert([run submit:paused generation:run.generation]);
        assert(![retired presentationLog:6.25]);
        assert([ticket.identityLog containsString:@"backend=Metal"]);
        assert(([ticket.identityLog containsString:[NSString stringWithFormat:@"generation=%llu ", run.generation]]));
        assert([ticket.identityLog containsString:@"submittedRevision=11 "]);
        assert([ticket.identityLog containsString:@"presentation=unsupported"]);
        NSString *resume = [ticket presentationLog:6.25];
        assert([resume containsString:@"presentedTimeNanos=6250000000"] && ticket.evidence.presented == 1);
        assert([resume containsString:@"replay=1"] && ![resume containsString:@"latencyNanos="]);
        paused.inputNanos = 6500000000;
        ++paused.revision;
        assert([run submit:paused generation:run.generation]);
        assert([[ticket presentationLog:6.516] containsString:@"latencyNanos=16000000"]);
        [run stop];
    }
}
