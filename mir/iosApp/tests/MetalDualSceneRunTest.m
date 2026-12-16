/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "../MetalSceneRun.h"
#import <assert.h>

static void checkLaunch(void) {
    assert(MirMetalSceneLaunch(@[@"MirProbe", @"m25"]));
    assert(!MirMetalSceneLaunch(@[@"m25-extra"]));
    assert(MirMetalSceneLaunch(@[@"m24"]));
}

#import "../MetalDualSceneRun.h"
#import <mir/bgfx_coordinator.h>
#import <QuartzCore/CAMetalLayer.h>

static __weak CAMetalLayer *windows[2];
static uint64_t serial, owner, generations[2];
static NSMutableString *events;
static mir_bgfx_plan last[2];
static char failure;

static int record(char command) {
    [events appendFormat:@"%c", command];
    return failure == command ? MIR_BGFX_RESOURCES : MIR_BGFX_OK;
}

static void checkLayer(CAMetalLayer *layer, int width, int height) {
    assert(layer && layer.presentsWithTransaction);
    assert(width > 0 && height > 0);
    assert(CGSizeEqualToSize(layer.drawableSize, CGSizeMake(width, height)));
}

int mir_bgfx_start(int backend, void *window, int width, int height, uint64_t *out) {
    assert(!owner && backend == MIR_BGFX_METAL);
    windows[0] = (__bridge CAMetalLayer *)window;
    checkLayer(windows[0], width, height);
    int status = record('S');
    if (!status) *out = owner = generations[0] = ++serial;
    return status;
}

int mir_bgfx_add(uint64_t session, void *window, int width, int height, uint64_t *out) {
    assert(owner && session == owner && !generations[1]);
    windows[1] = (__bridge CAMetalLayer *)window;
    assert(windows[1] != windows[0]);
    checkLayer(windows[1], width, height);
    int status = record('A');
    if (!status) *out = generations[1] = ++serial;
    return status;
}

int mir_bgfx_resize(uint64_t session, uint64_t generation, int width, int height, uint64_t *out) {
    int index = generation != generations[0];
    assert(owner && session == owner && generation && generation == generations[index]);
    checkLayer(windows[index], width, height);
    int status = record(index ? 'r' : 'R');
    if (!status) *out = generations[index] = ++serial;
    return status;
}

int mir_bgfx_remove(uint64_t session, uint64_t generation) {
    assert(owner && session == owner && generation && generation == generations[1] && windows[1]);
    int status = record('D');
    if (!status) generations[1] = 0;
    return status;
}

int mir_bgfx_frame(uint64_t session, const mir_bgfx_plan *plans, size_t count) {
    assert(owner && session == owner && count == (generations[1] ? 2 : 1));
    for (size_t i = 0; i < count; ++i) {
        assert(windows[i] && plans[i].generation == generations[i]);
        assert(plans[i].camera.version == MIR_CAMERA_SNAPSHOT_VERSION);
        assert(plans[i].camera.pixels_per_unit > 0 && plans[i].marker_radius > 0);
        last[i] = plans[i];
    }
    return record('F');
}

int mir_bgfx_stop(uint64_t session) {
    assert(owner && session == owner && windows[0] && (!generations[1] || windows[1]));
    int status = record('X');
    if (!status) owner = generations[0] = generations[1] = 0;
    return status;
}

static void checkClip(int index, int x, int y, int width, int height) {
    mir_bgfx_clip clip = last[index].clip;
    assert(clip.x == x && clip.y == y && clip.width == width && clip.height == height);
}

static void checkSameScene(mir_bgfx_plan a, mir_bgfx_plan b) {
    assert(a.scene_revision == b.scene_revision && a.grid_rgb == b.grid_rgb);
    assert(a.marker_x == b.marker_x && a.marker_y == b.marker_y);
    assert(a.camera.revision == b.camera.revision && a.camera.timestamp_nanos == b.camera.timestamp_nanos);
    assert(a.camera.center.tile_x == b.camera.center.tile_x && a.camera.center.tile_y == b.camera.center.tile_y);
}

static void checkPair(void) {
    assert(MirMetalDualLaunch(@[@"MirProbe", @"m25"]));
    assert(!MirMetalDualLaunch(@[@"m24"]) && !MirMetalDualLaunch(@[@"m25-extra"]));
    MetalDualSceneRun *run = [MetalDualSceneRun new];
    events = [NSMutableString string];
    CAMetalLayer *a = [CAMetalLayer layer], *b = [CAMetalLayer layer];
    CGSize big = CGSizeMake(400, 200), small = CGSizeMake(300, 160);
    assert(![run frame:0 secondary:0]);
    assert(![run update:a pixels:big secondary:a pixels:small]);
    assert(![run update:a pixels:big secondary:b pixels:CGSizeZero]);
    assert(![run update:a pixels:CGSizeMake(NAN, 1) secondary:b pixels:small]);
    assert(!events.length);
    assert([run update:a pixels:big secondary:b pixels:small]);
    assert([run update:a pixels:big secondary:b pixels:small]);
    assert(windows[0] == a && windows[1] == b);
    uint64_t first = run.primaryGeneration, second = run.secondaryGeneration;
    assert(first == owner && second == generations[1] && second != first);
    MirMetalEvidence *ea = run.primaryEvidence, *eb = run.secondaryEvidence;
    assert(ea && eb && ea != eb);
    [ea recordWidth:400 height:200 matchesLayer:YES];
    [eb recordWidth:300 height:160 matchesLayer:YES];
    assert(!ea.mismatched && !eb.mismatched && ea.acquired == 1 && eb.acquired == 1);
    assert(![run frame:second secondary:first] && ![run frame:first secondary:0]);
    assert([run frame:first secondary:second]);
    assert([events isEqualToString:@"SAF"]);
    assert(last[0].grid_rgb != last[1].grid_rgb);
    checkClip(0, 40, 0, 320, 200);
    checkClip(1, 0, 16, 300, 128);
    mir_bgfx_plan originalA = last[0], originalB = last[1];
    assert(![run touch:CGPointMake(39, 50) secondary:NO generation:first]);
    assert(![run touch:CGPointMake(360, 50) secondary:NO generation:first]);
    assert(![run touch:CGPointMake(40, 144) secondary:YES generation:second]);
    assert(![run touch:CGPointMake(NAN, 50) secondary:YES generation:second]);
    assert(![run touch:CGPointMake(100, 50) secondary:YES generation:first]);
    assert([run frame:first secondary:second]);
    checkSameScene(originalA, last[0]);
    checkSameScene(originalB, last[1]);
    assert([run touch:CGPointMake(100, 50) secondary:NO generation:first]);
    assert([run frame:first secondary:second]);
    assert(last[0].scene_revision > originalA.scene_revision && last[0].camera.revision > originalA.camera.revision);
    assert(last[0].marker_x == 100 && last[0].marker_y == 50);
    assert(last[0].camera.center.tile_x != originalA.camera.center.tile_x);
    checkSameScene(originalB, last[1]);
    mir_bgfx_plan movedA = last[0];
    assert([run touch:CGPointMake(225, 120) secondary:YES generation:second]);
    assert([run frame:first secondary:second]);
    checkSameScene(movedA, last[0]);
    assert(last[1].scene_revision > originalB.scene_revision && last[1].camera.revision > originalB.camera.revision);
    assert(last[1].marker_x == 225 && last[1].marker_y == 120);
    mir_bgfx_plan movedB = last[1];
    assert([events isEqualToString:@"SAFFFF"]);

    [events setString:@""];
    assert([run update:a pixels:small secondary:b pixels:small]);
    assert(run.primaryEvidence != ea && run.secondaryEvidence == eb && run.secondaryGeneration == second);
    assert(![run frame:first secondary:second]);
    assert(![run touch:CGPointMake(80, 80) secondary:NO generation:first]);
    first = run.primaryGeneration;
    assert(first != owner && [run frame:first secondary:second]);
    checkClip(0, 30, 0, 240, 160);
    checkSameScene(movedB, last[1]);
    assert(last[0].marker_x == 75 && last[0].marker_y == 40);
    ea = run.primaryEvidence;
    assert([run update:a pixels:small secondary:b pixels:big]);
    assert(run.primaryEvidence == ea && run.secondaryEvidence != eb);
    [eb recordPresentation:10];
    assert(!run.secondaryEvidence.presented);
    assert(![run frame:first secondary:second]);
    second = run.secondaryGeneration;
    assert([run frame:first secondary:second]);
    checkClip(1, 0, 20, 400, 160);
    assert(last[1].marker_x == 300 && last[1].marker_y == 150);
    movedB = last[1];
    assert([events isEqualToString:@"RFrF"]);

    [events setString:@""];
    assert([run update:a pixels:small secondary:nil pixels:CGSizeZero]);
    assert(!run.secondaryGeneration && !run.secondaryEvidence);
    assert(![run frame:first secondary:second] && [run frame:first secondary:0]);
    b = [CAMetalLayer layer];
    assert([run update:a pixels:small secondary:b pixels:big]);
    assert(run.primaryEvidence == ea && ![run frame:first secondary:second]);
    assert(![run touch:CGPointMake(90, 90) secondary:YES generation:second]);
    second = run.secondaryGeneration;
    assert([run frame:first secondary:second]);
    checkSameScene(movedB, last[1]);
    assert([run update:a pixels:small secondary:[CAMetalLayer layer] pixels:big]);
    assert(![run frame:first secondary:second] && run.primaryGeneration == first);
    second = run.secondaryGeneration;
    assert([events isEqualToString:@"DFAFDA"]);
    [events setString:@""];
    assert([run update:[CAMetalLayer layer] pixels:small secondary:b pixels:big]);
    assert(run.primaryGeneration != first && run.secondaryGeneration != second);
    assert(![run frame:first secondary:second]);
    assert([run frame:run.primaryGeneration secondary:run.secondaryGeneration]);
    checkSameScene(movedB, last[1]);
    [run stop];
    [run stop];
    assert(!run.primaryGeneration && !run.secondaryGeneration && !run.primaryEvidence && !run.secondaryEvidence);
    assert([events isEqualToString:@"XSAFX"]);
    assert([run update:a pixels:big secondary:b pixels:small]);
    assert([run frame:run.primaryGeneration secondary:run.secondaryGeneration]);
    checkSameScene(movedA, last[0]);
    [run stop];
}

static void checkErrors(void) {
    for (const char *op = "SArRDF"; *op; ++op) {
        MetalDualSceneRun *run = [MetalDualSceneRun new];
        CAMetalLayer *a = [CAMetalLayer layer], *b = [CAMetalLayer layer];
        CGSize size = CGSizeMake(300, 200), changed = CGSizeMake(201, 111);
        failure = *op;
        BOOL started = [run update:a pixels:size secondary:b pixels:size];
        switch (failure) {
            case 'S': case 'A': assert(!started); break;
            case 'r': assert(started && ![run update:a pixels:size secondary:b pixels:changed]); break;
            case 'R': assert(started && ![run update:a pixels:changed secondary:b pixels:size]); break;
            case 'D': assert(started && ![run update:a pixels:size secondary:nil pixels:CGSizeZero]); break;
            case 'F': assert(started && ![run frame:run.primaryGeneration secondary:run.secondaryGeneration]); break;
        }
        assert(!owner && !run.primaryGeneration && !run.secondaryGeneration);
        failure = 0;
        assert([run update:a pixels:changed secondary:b pixels:changed]);
        assert([run frame:run.primaryGeneration secondary:run.secondaryGeneration]);
        checkClip(0, 20, 0, 161, 111);
        checkClip(1, 0, 11, 201, 89);
        assert(![run update:a pixels:CGSizeZero secondary:b pixels:changed] && !owner);
    }
}

int main(void) {
    @autoreleasepool {
        checkLaunch();
        checkPair();
        checkErrors();
        puts("Metal dual scene launch, isolation, touch, resize, reattachment and failures passed");
    }
}
