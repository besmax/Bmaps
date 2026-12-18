/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "../MetalProbeRun.h"
#import <assert.h>

static NSMutableString *events;
static char failure;
static __weak id windows[4];
static int liveCount;

static int record(char operation) {
    for (int i = 0; i < liveCount; ++i) assert(windows[i]);
    [events appendFormat:@"%c", operation];
    return failure == operation ? 7 : 0;
}

static void checkWindow(void *window, int width, int height) {
    assert(width == 801 && height == 610);
    assert(window && window == (__bridge void *)windows[liveCount - 1]);
}

int mir_probe_start(const char *files_dir, int backend, void *window, int width, int height) {
    assert(strcmp(files_dir, "/tmp/m19") == 0 && backend == 3);
    checkWindow(window, width, height);
    return record('S');
}

int mir_probe_replace(void *window, int width, int height) {
    checkWindow(window, width, height);
    return record('R');
}

int mir_probe_add(void *window, int width, int height) {
    checkWindow(window, width, height);
    return record('A');
}

int mir_probe_frame(void) { return record('F'); }
void mir_probe_stop(void) { record('X'); liveCount = 0; }
void mir_probe_loss(void) { record('L'); }

static id show(MirMetalSurface surface) {
    assert(liveCount < 3);
    assert(surface == (liveCount == 2 ? MirMetalSecondary : MirMetalPrimary));
    NSObject *layer = [NSObject new];
    windows[liveCount++] = layer;
    return layer;
}

static MetalProbeRun *start(MirMetalMode mode, char fail) {
    events = [NSMutableString string];
    failure = fail;
    liveCount = 0;
    return [[MetalProbeRun alloc] initWithDirectory:@"/tmp/m19" mode:mode width:801 height:610];
}

static void finish(MetalProbeRun *run, NSString *expected) {
    for (int i = 0; i < 300; ++i) {
        @autoreleasepool {
            if (![run tick:^id(MirMetalSurface surface) { return show(surface); }]) break;
        }
    }
    assert([events isEqualToString:expected]);
    [run stop];
    assert(![run tick:^id(MirMetalSurface surface) { abort(); }]);
    assert([events isEqualToString:expected]);
    for (int i = 0; i < 4; ++i) assert(!windows[i]);
}

int main(void) {
    @autoreleasepool {
        assert(MirMetalLaunch(@[], YES) == MirMetalDisabled);
        assert(MirMetalLaunch(@[@"probe", @"alternate"], YES) == MirMetalDisabled);
        assert(MirMetalLaunch(@[@"m19-loss"], YES) == MirMetalDisabled);
        assert(MirMetalLaunch(@[@"m19"], YES) == MirMetalLifecycle);
        assert(MirMetalLaunch(@[@"m19"], NO) == MirMetalLifecycle);
        NSArray *loss = @[@"m19", @"m19-loss"];
        assert(MirMetalLaunch(loss, NO) == MirMetalDisabled);
        assert(MirMetalLaunch(loss, YES) == MirMetalLoss);

        NSString *frames = [@"" stringByPaddingToLength:30 withString:@"F" startingAtIndex:0];
        finish(start(MirMetalLifecycle, 0), [NSString stringWithFormat:
            @"S%@R%@A%@XS%@X", frames, frames, frames, frames]);
        finish(start(MirMetalLoss, 0), [NSString stringWithFormat:@"S%@LX", frames]);
        finish(start(MirMetalLifecycle, 'S'), @"S");
        finish(start(MirMetalLoss, 'F'), @"SFX");
        finish(start(MirMetalLifecycle, 'R'), [NSString stringWithFormat:@"S%@RX", frames]);
        finish(start(MirMetalLifecycle, 'A'), [NSString stringWithFormat:@"S%@R%@AX", frames, frames]);

        MetalProbeRun *run = start(MirMetalLoss, 0);
        @autoreleasepool {
            assert([run tick:^id(MirMetalSurface surface) { return show(surface); }]);
        }
        [run stop];
        finish(run, @"SFX");
    }
}
