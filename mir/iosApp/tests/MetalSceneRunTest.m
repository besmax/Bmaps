/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "../MetalSceneRun.h"
#import <assert.h>

static void checkDrawableEvidence(void) {
    MirMetalEvidence *first = [[MirMetalEvidence alloc] initWithWidth:801 height:610];
    MirMetalEvidence *second = [[MirMetalEvidence alloc] initWithWidth:310 height:205];
    assert(first.acquired == 0 && first.unavailable == 0 && first.mismatched == 0);
    [first recordUnavailable];
    [first recordWidth:801 height:610 matchesLayer:YES];
    [first recordWidth:800 height:610 matchesLayer:YES];
    [first recordWidth:801 height:610 matchesLayer:NO];
    assert(first.acquired == 3 && first.unavailable == 1 && first.mismatched == 2);
    [first recordPresentation:0];
    [first recordPresentation:NAN];
    [first recordPresentation:1.75];
    assert(first.presented == 1 && first.lastPresentedTime == 1.75);
    assert(second.acquired == 0 && second.presented == 0);
}

static void checkLaunch(void) {
    assert(!MirMetalSceneLaunch(@[]));
    assert(!MirMetalSceneLaunch(@[@"m19"]));
    assert(!MirMetalSceneLaunch(@[@"m24-extra"]));
    assert(MirMetalSceneLaunch(@[@"MirProbe", @"m24"]));
}


#import <mir/bgfx_coordinator.h>
#import <QuartzCore/CAMetalLayer.h>

static __weak CAMetalLayer *expectedLayer;
static CGSize expectedSize;
static uint64_t owner, generation, serial;
static NSMutableString *events;
static char failure;

static int record(char op) {
    [events appendFormat:@"%c", op];
    return op == failure ? MIR_BGFX_INVALID : 0;
}

static void checkSize(int width, int height) {
    assert(width == expectedSize.width && height == expectedSize.height);
    assert(expectedLayer.presentsWithTransaction);
    assert(CGSizeEqualToSize(expectedLayer.drawableSize, expectedSize));
}

int mir_bgfx_start(int backend, void *window, int width, int height, uint64_t *out) {
    assert(!owner && backend == 3 && window == (__bridge void *)expectedLayer && window);
    checkSize(width, height);
    int status = record('S');
    if (!status) *out = owner = generation = ++serial;
    return status;
}

int mir_bgfx_resize(uint64_t session, uint64_t target, int width, int height, uint64_t *out) {
    assert(session == owner && target == generation);
    checkSize(width, height);
    int status = record('R');
    if (!status) *out = generation = ++serial;
    return status;
}

int mir_bgfx_frame(uint64_t session, const mir_bgfx_plan *plans, size_t count) {
    assert(owner && session == owner && count == 1 && plans->generation == generation);
    assert(plans->clip.x == 0 && plans->clip.y == 0);
    assert(plans->clip.width == expectedSize.width && plans->clip.height == expectedSize.height);
    assert(plans->camera.version == MIR_CAMERA_SNAPSHOT_VERSION && plans->camera.pixels_per_unit > 0);
    assert(plans->grid_rgb == 0xffffff && plans->marker_radius > 0);
    assert(plans->marker_x == expectedSize.width / 2 && plans->marker_y == expectedSize.height / 2);
    return record('F');
}

int mir_bgfx_stop(uint64_t session) {
    assert(expectedLayer && owner && owner == session);
    int status = record('X');
    if (!status) owner = generation = 0;
    return status;
}

static void checkLifecycle(void) {
    MetalSceneRun *run = [MetalSceneRun new];
    events = [NSMutableString string];
    assert(![run frame:0]);
    assert(CGSizeEqualToSize(MirMetalPixelSize(CGSizeMake(200.25, 100.75), 2), CGSizeMake(401, 202)));
    assert(CGSizeEqualToSize(MirMetalPixelSize(CGSizeMake(NAN, 1), 2), CGSizeZero));
    assert(CGSizeEqualToSize(MirMetalPixelSize(CGSizeMake(1, 1), 0), CGSizeZero));
    assert(CGSizeEqualToSize(MirMetalPixelSize(CGSizeMake(1e20, 1), 1), CGSizeZero));
    MirMetalEvidence *first;
    @autoreleasepool {
        CAMetalLayer *layer = [CAMetalLayer layer];
        expectedLayer = layer;
        expectedSize = CGSizeMake(801, 610);
        assert([run update:layer pixels:expectedSize]);
        first = run.evidence;
        assert(first && run.generation == generation);
        assert([run update:layer pixels:expectedSize]);
        assert([run frame:run.generation]);
        uint64_t old = run.generation;
        expectedSize = CGSizeMake(310, 205);
        assert([run update:layer pixels:expectedSize]);
        assert(run.evidence && run.evidence != first);
        assert(run.generation != old && run.generation == generation);
        assert(![run frame:old]);
        assert([run frame:run.generation]);
    }
    assert(expectedLayer);
    [run stop];
    [run stop];
    assert(![run frame:serial] && !run.generation && !run.evidence);
    assert([events isEqualToString:@"SFRFX"]);

    CAMetalLayer *layer = [CAMetalLayer layer];
    expectedLayer = layer;
    assert(![run update:layer pixels:CGSizeZero]);
    failure = 'S';
    assert(![run update:layer pixels:expectedSize]);
    assert(!run.generation && ![run frame:0]);
    failure = 0;
    assert([run update:layer pixels:expectedSize]);
    assert(![run frame:serial - 1]);
    failure = 'R';
    expectedSize = CGSizeMake(500, 300);
    assert(![run update:layer pixels:expectedSize]);
    assert(!run.generation && ![run frame:serial]);
    failure = 'F';
    assert([run update:layer pixels:expectedSize]);
    assert(![run frame:run.generation]);
    assert(!run.generation);
    failure = 0;
    assert([run update:layer pixels:expectedSize]);
    assert(![run update:layer pixels:CGSizeZero]);
    assert(!run.generation && ![run frame:serial]);
    assert([events isEqualToString:@"SFRFXSSRXSFXSX"]);
}

static void checkFailedReplacement(void) {
    MetalSceneRun *run = [MetalSceneRun new];
    events = [NSMutableString string];
    @autoreleasepool {
        CAMetalLayer *first = [CAMetalLayer layer];
        expectedLayer = first;
        expectedSize = CGSizeMake(100, 100);
        assert([run update:first pixels:expectedSize]);
    }
    CAMetalLayer *next = [CAMetalLayer layer];
    failure = 'X';
    assert(![run update:next pixels:expectedSize]);
    assert(!run.generation && expectedLayer);
    assert(![run update:next pixels:CGSizeMake(200, 200)]);
    assert(!run.generation && expectedLayer);
    failure = 0;
    [run stop];
    expectedLayer = next;
    assert([run update:next pixels:expectedSize]);
    [run stop];
    assert([events isEqualToString:@"SXXXSX"]);
}

int main(void) {
    @autoreleasepool {
        checkLaunch();
        checkDrawableEvidence();
        checkLifecycle();
        checkFailedReplacement();
        puts("Metal scene launch, drawable evidence and lifecycle passed");
    }
}
