/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "../MetalDualSceneRun.h"
#import <MirProbe/MirProbe.h>
#import <QuartzCore/CAMetalLayer.h>
#import <mir/bgfx_coordinator.h>
#import <assert.h>

static int policies, switches, starts, stops;
static BOOL safe, blocked;

@implementation MirProbeIosRendererRecovery
- (instancetype)initWithDirectory:(NSString *)directory arguments:(NSArray<NSString *> *)arguments {
    assert(directory.isAbsolutePath && ++policies == 1);
    safe = [arguments containsObject:@"m26-safe"];
    return [super init];
}
- (BOOL)allowed { return !safe; }
- (NSString *)fatalPath { return @"/absolute/fatal"; }
- (NSString *)beginAttempt { return safe ? nil : @"mir26:test:1:Metal"; }
- (void)finishAttemptFailed:(BOOL)failed { assert(failed && !blocked); safe = YES; }
- (BOOL)presented { return YES; }
@end

int mir_bgfx_arm(const char *path, const char *token) {
    assert(path && token);
    return 0;
}
int mir_bgfx_start(int backend, void *window, int width, int height, uint64_t *out) {
    assert(backend && window && width && height && ++starts == 1);
    if (!blocked) return MIR_BGFX_INIT;
    *out = 1;
    return 0;
}
int mir_bgfx_add(uint64_t session, void *window, int width, int height, uint64_t *out) {
    assert(session && window && width && height);
    *out = 2;
    return 0;
}
int mir_bgfx_resize(uint64_t session, uint64_t generation, int width, int height, uint64_t *out) {
    assert(session && generation && width && height && out);
    abort();
}
int mir_bgfx_remove(uint64_t session, uint64_t generation) {
    assert(session && generation);
    abort();
}
int mir_bgfx_frame(uint64_t session, const mir_bgfx_plan *plans, size_t count) {
    assert(session && plans && count == 2 && !stops);
    return MIR_BGFX_RESOURCES;
}
int mir_bgfx_stop(uint64_t session) {
    assert(session);
    ++stops;
    return blocked ? MIR_BGFX_THREAD : MIR_BGFX_OK;
}

int main(int argc, char **argv) {
    @autoreleasepool {
        if (argc > 1 && !strcmp(argv[1], "safe")) {
            assert(!MirMetalPrepare(@[@"m26-safe", @"m25"]));
            assert(!MirMetalPrepare(@[@"m26-reset"]));
            assert(!starts && policies == 1);
            return 0;
        }
        assert(MirMetalPrepare(@[@"m25"]));
        [NSNotificationCenter.defaultCenter addObserverForName:@"MirMetalFallback" object:nil queue:nil
            usingBlock:^(NSNotification *event) {
                assert(event && safe && !blocked && NSThread.isMainThread);
                ++switches;
            }];
        MetalDualSceneRun *pair = [MetalDualSceneRun new];
        CAMetalLayer *a = [CAMetalLayer layer], *b = [CAMetalLayer layer];
        CGSize size = CGSizeMake(100, 100);
        blocked = argc > 1;
        BOOL started = [pair update:a pixels:size secondary:b pixels:size];
        assert(started == blocked);
        if (started) {
            assert(![pair frame:1 secondary:2] && stops == 1 && !switches);
            assert(![pair touch:CGPointMake(50, 50) secondary:YES generation:2]);
            assert(![pair frame:1 secondary:2]);
            blocked = NO;
            [pair stop];
        }
        assert(![pair update:a pixels:size secondary:b pixels:size]);
        [NSRunLoop.mainRunLoop runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.02]];
        assert(starts == 1 && switches == 1);
    }
}
