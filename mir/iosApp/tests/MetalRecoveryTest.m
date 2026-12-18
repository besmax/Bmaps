/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "../MetalSceneRun.h"
#if MIR_M25
#import "../MetalDualSceneRun.h"
#endif
#import <MirProbe/MirProbe.h>
#import <mir/bgfx_coordinator.h>
#import <QuartzCore/CAMetalLayer.h>
#import <assert.h>

static int attempts, arms, starts, successes, failures, presentations;
static BOOL active, armed, exhausted;
static uint64_t serial, owner;
static NSString *token;
static char fault;

@implementation MirProbeIosRendererRecovery
- (instancetype)initWithDirectory:(NSString *)directory arguments:(NSArray<NSString *> *)arguments {
    assert(directory.isAbsolutePath && [arguments containsObject:@"m24"]);
    return [super init];
}
- (BOOL)allowed { return !exhausted; }
- (NSString *)fatalPath { return @"/absolute/fatal"; }
- (NSString *)beginAttempt {
    if (active || exhausted) return nil;
    active = YES;
    token = [NSString stringWithFormat:@"mir26:test:%d:Metal", ++attempts];
    return token;
}
- (void)finishAttemptFailed:(BOOL)failed {
    assert(active && !owner && !armed);
    active = NO;
    exhausted = failed;
    if (failed) ++failures;
    else ++successes;
}
- (BOOL)presented {
    assert(active && owner && NSThread.isMainThread);
    ++presentations;
    return YES;
}
@end

int mir_bgfx_arm(const char *path, const char *value) {
    assert(active && !owner && !armed && !strcmp(path, "/absolute/fatal"));
    assert(!strcmp(value, token.UTF8String) && ++arms == attempts);
    if (fault == 'a') return MIR_BGFX_INVALID;
    armed = YES;
    return 0;
}

int mir_bgfx_start(int backend, void *window, int width, int height, uint64_t *out) {
    assert(active && armed && !owner && backend == MIR_BGFX_METAL && window && width && height);
    ++starts;
    if (fault == 's') {
        armed = NO;
        return MIR_BGFX_INIT;
    }
    *out = owner = ++serial;
    return 0;
}

int mir_bgfx_resize(uint64_t session, uint64_t generation, int width, int height, uint64_t *out) {
    assert(session == owner && active && generation && width && height);
    if (fault == 'r') return MIR_BGFX_RESOURCES;
    *out = ++serial;
    return 0;
}

int mir_bgfx_add(uint64_t session, void *window, int width, int height, uint64_t *out) {
    assert(session == owner && active && window && width && height);
    if (fault == 'd') return MIR_BGFX_RESOURCES;
    *out = ++serial;
    return 0;
}

int mir_bgfx_remove(uint64_t session, uint64_t generation) {
    assert(session == owner && generation);
    return 0;
}

int mir_bgfx_frame(uint64_t session, const mir_bgfx_plan *plans, size_t count) {
    assert(session == owner && active && count && plans[0].generation);
    return fault == 'f' ? MIR_BGFX_RESOURCES : 0;
}

int mir_bgfx_stop(uint64_t session) {
    assert(active && armed && owner && session == owner);
    if (fault == 'x' || fault == 'r') return MIR_BGFX_THREAD;
    owner = 0;
    armed = NO;
    return 0;
}

static void drain(void) {
    [NSRunLoop.mainRunLoop runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.02]];
}

int main(int argc, char **argv) {
    @autoreleasepool {
        MetalSceneRun *run = [MetalSceneRun new];
        CAMetalLayer *a = [CAMetalLayer layer];
        CGSize size = CGSizeMake(100, 100);
        assert(![run update:a pixels:size] && !arms && !starts);
#ifndef BEFORE_PREPARE_ONLY
        assert(MirMetalPrepare(@[@"MirProbe", @"m24"]));
        fault = argc > 1 ? argv[1][0] : 0;
        if (fault == 'a' || fault == 's') {
            assert(![run update:a pixels:size] && ![run update:a pixels:size]);
            assert(failures == 1 && arms == 1 && starts == (fault == 's'));
            return 0;
        }
#if MIR_M25
        MetalDualSceneRun *pair = [MetalDualSceneRun new];
        CAMetalLayer *b = [CAMetalLayer layer];
        if (fault == 'd') {
            assert(![pair update:a pixels:size secondary:b pixels:size]);
            assert(![pair update:a pixels:size secondary:b pixels:size]);
            assert(failures == 1 && starts == 1);
            return 0;
        }
        assert([pair update:a pixels:size secondary:b pixels:size]);
        assert([pair frame:pair.primaryGeneration secondary:pair.secondaryGeneration]);
        MirMetalEvidence *old = pair.secondaryEvidence;
        [old recordWidth:100 height:100 matchesLayer:YES];
        if (fault == 'r') {
            uint64_t previous = pair.secondaryGeneration;
            assert(![pair update:a pixels:CGSizeMake(50, 50) secondary:b pixels:size]);
            assert(active && !pair.primaryGeneration && !pair.secondaryGeneration);
            assert(![pair touch:CGPointMake(50, 50) secondary:YES generation:previous]);
            [old recordPresentation:42];
            drain();
            assert(!presentations);
            fault = 0;
            [pair stop];
            assert(!active && failures == 1);
            return 0;
        }
        assert([pair update:a pixels:size secondary:b pixels:CGSizeMake(50, 50)]);
        [old recordPresentation:42];
        drain();
        assert(!presentations && arms == 1 && starts == 1);
        [pair.secondaryEvidence recordWidth:50 height:50 matchesLayer:YES];
        [pair.secondaryEvidence recordPresentation:14];
        drain();
        assert(presentations == 1);
        assert([pair update:[CAMetalLayer layer] pixels:size secondary:b pixels:size]);
        assert(arms == 2 && starts == 2 && successes == 1);
        [pair stop];
        assert(successes == 2 && !active);
#else
        assert([run update:a pixels:size]);
        if (fault == 'f') {
            assert(![run frame:run.generation] && ![run update:a pixels:size] && failures == 1);
            return 0;
        }
        if (fault == 'x') {
            [run stop];
            assert(active && !successes && !failures);
            assert(![run update:[CAMetalLayer layer] pixels:size] && starts == 1);
            fault = 0;
            [run stop];
            assert(!active && !owner);
            return 0;
        }
        MirMetalEvidence *old = run.evidence;
        [old recordWidth:100 height:100 matchesLayer:YES];
        [old recordPresentation:NAN];
        [old recordPresentation:0];
        assert([run frame:run.generation]);
        assert([run update:a pixels:CGSizeMake(50, 50)]);
        [old recordPresentation:12];
        [run.evidence recordWidth:42 height:50 matchesLayer:YES];
        [run.evidence recordPresentation:12];
        drain();
        assert(!presentations && starts == 1 && arms == 1);
        [run stop];
        assert([run update:a pixels:size] && starts == 2 && successes == 1);
        [run.evidence recordWidth:100 height:100 matchesLayer:YES];
        assert([run frame:run.generation]);
        drain();
        assert(!presentations);
        [run.evidence recordPresentation:1];
        drain();
        assert(presentations == 1);
        [run stop];
        assert(!active && successes == 2);
#endif
#else
        (void)argc;
        (void)argv;
        drain();
#endif
    }
}
