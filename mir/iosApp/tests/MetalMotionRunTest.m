/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "../MetalMotionRun.h"
#import <MirProbe/MirProbe.h>
#import <assert.h>

static int arms, starts, stops, frames, healthy, failures;
static BOOL fail, safe;
static uint64_t generation, owner;
static MirMotionSample input;
static double expectedX, expectedY;
static MetalMotionLayer *layer;
static MetalMotionTicket *ticket;

@implementation MirProbeIosRendererRecovery
- (instancetype)initWithDirectory:(NSString *)directory arguments:(NSArray<NSString *> *)arguments {
    assert(directory.isAbsolutePath && [arguments containsObject:@"m27"]);
    safe = [arguments containsObject:@"m26-safe"];
    return [super init];
}
- (BOOL)allowed { return !safe && !failures; }
- (NSString *)fatalPath { return @"/test/fatal"; }
- (NSString *)beginAttempt { return self.allowed ? @"token" : nil; }
- (void)finishAttemptFailed:(BOOL)failed {
    assert(!owner);
    if (failed) ++failures;
}
- (BOOL)presented { ++healthy; return YES; }
@end

int mir_bgfx_arm(const char *path, const char *token) {
    assert(!strcmp(path, "/test/fatal") && !strcmp(token, "token"));
    ++arms;
    return 0;
}

int mir_bgfx_start(int backend, void *window, int width, int height, uint64_t *out) {
    assert(!owner && ++starts == arms && backend == MIR_BGFX_METAL);
    assert(window == (__bridge void *)layer && width > 0 && height > 0);
    *out = owner = ++generation;
    return 0;
}

int mir_bgfx_resize(uint64_t session, uint64_t prior, int width, int height, uint64_t *out) {
    assert(session == owner && prior == generation && width > 0 && height > 0);
    *out = ++generation;
    return 0;
}

static int recordFrame(uint64_t session, const mir_bgfx_plan *plan, size_t count, BOOL raster) {
    assert(owner && session == owner && count == 1 && plan->generation == generation);
    assert(plan->clip.x == 0 && plan->clip.y == 0);
    assert(plan->clip.width == input.width && plan->clip.height == input.height);
    assert(plan->camera.version == MIR_CAMERA_SNAPSHOT_VERSION);
    assert(plan->camera.timestamp_nanos == input.inputNanos && plan->camera.revision == input.revision);
    assert(raster == ([NSProcessInfo.processInfo.arguments containsObject:@"raster"] ||
                      [NSProcessInfo.processInfo.arguments containsObject:@"shared"] ||
                      [NSProcessInfo.processInfo.arguments containsObject:@"unique"] ||
                      [NSProcessInfo.processInfo.arguments containsObject:@"track"] ||
                      [NSProcessInfo.processInfo.arguments containsObject:@"polygon"] ||
                      [NSProcessInfo.processInfo.arguments containsObject:@"clips"]));
    assert(plan->revision_patch == !raster);
    assert(plan->base_marker == [NSProcessInfo.processInfo.arguments containsObject:@"base"]);
    if (plan->base_marker) {
        assert(plan->gpu_marker == 0);
    } else {
        assert(plan->gpu_marker == [NSProcessInfo.processInfo.arguments containsObject:@"gpu"]);
    }
    assert(plan->camera.pixels_per_unit == input.scale && plan->camera.clockwise_degrees == input.degrees);
    mir_screen_point point;
    assert(mir_camera_project(&plan->camera, (mir_plane_point){0}, &point) == MIR_OK);
    assert(fabs(point.x + input.width / 2.0 - plan->marker_x) < .001);
    assert(fabs(point.y + input.height / 2.0 - plan->marker_y) < .001);
    assert(fabs(plan->marker_x - expectedX) < .001 && fabs(plan->marker_y - expectedY) < .001);
    assert(plan->marker_radius == 10 && layer.presentsWithTransaction == !input.alternate);
    ++frames;
    ticket = layer.submission;
    assert(ticket);
    return fail ? MIR_BGFX_RESOURCES : 0;
}

int mir_bgfx_frame(uint64_t owner, const mir_bgfx_plan *plan, size_t count) {
    return recordFrame(owner, plan, count, NO);
}

int mir_raster_sample(uint64_t owner, const mir_bgfx_plan *plan) {
    return recordFrame(owner, plan, 1, YES);
}

int mir_marker_sample(uint64_t owner, const mir_bgfx_plan *plan, int mode) {
    if (mode == 3) assert([NSProcessInfo.processInfo.arguments containsObject:@"shared"]);
    else if (mode == 4) assert([NSProcessInfo.processInfo.arguments containsObject:@"unique"]);
    else if (mode == 5) assert([NSProcessInfo.processInfo.arguments containsObject:@"track"]);
    else if (mode == 6) assert([NSProcessInfo.processInfo.arguments containsObject:@"polygon"]);
    else assert(mode == 2 && [NSProcessInfo.processInfo.arguments containsObject:@"clips"]);
    return recordFrame(owner, plan, 1, YES);
}

int mir_bgfx_stop(uint64_t session) {
    assert(owner && owner == session);
    ++stops;
    owner = 0;
    return 0;
}

static void drain(void) {
    [NSRunLoop.mainRunLoop runUntilDate:[NSDate dateWithTimeIntervalSinceNow:.02]];
}

int main(int argc, char **argv) {
    @autoreleasepool {
        assert(!MirMetalMotionLaunch(@[@"m27extra"]) && !MirMetalMotionLaunch(@[@"m25"]));
        assert(MirMetalMotionLaunch(@[@"m27", @"Combined"]));
        layer = [MetalMotionLayer layer];
        MetalMotionRun *run = [MetalMotionRun new];
        CGSize size = CGSizeMake(801, 605);
        if (argc > 1 && !strcmp(argv[1], "safe")) {
            assert(!MirMetalPrepare(@[@"m27", @"m26-safe"]));
            assert(![run update:layer pixels:size] && !arms && !starts);
            return 0;
        }
        assert(MirMetalPrepare(@[@"m27"]));
        assert([run update:layer pixels:size]);
        uint64_t first = run.generation;
        input = (MirMotionSample){801, 605, 1, 1000000000, -5.25, 4, 2, 90, NO};
        expectedX = 408.5;
        expectedY = 313;
        assert([run submit:input generation:first]);
        assert(!layer.submission && !healthy && frames == 1);
        assert(![run submit:input generation:first] && frames == 1);
        MetalMotionTicket *old = ticket;
        [old.evidence recordWidth:801 height:605 matchesLayer:YES];
        assert(![old presentationLog:NAN] && ![old presentationLog:0] && ![old presentationLog:.99]);
        assert(!old.evidence.presented);
        input.revision++;
        input.inputNanos += 5000000;
        input.alternate = YES;
        assert([run submit:input generation:first]);
        NSString *log = [old presentationLog:1.016];
        assert([log containsString:@"inputNanos=1000000000"] && [log containsString:@"presentedTimeNanos=1016000000"]);
        assert([log containsString:@"latencyNanos=16000000"] && [log containsString:@"revision=1 "]);
        assert([log containsString:@"x=408.500"] && [log containsString:@"y=313.000"]);
        drain();
        assert(healthy == 1);
        assert([run update:layer pixels:CGSizeMake(100, 100)]);
        assert(![run submit:input generation:first] && ![run submit:input generation:run.generation]);
        assert(frames == 2 && starts == 1);
        [run stop];
        assert(![run submit:input generation:first] && !owner);
        assert([run update:layer pixels:size] && arms == 2);
        assert([run submit:input generation:run.generation]);
        [ticket.evidence recordWidth:801 height:605 matchesLayer:YES];
        [run stop];
        assert(![ticket presentationLog:1.02]);
        drain();
        assert(healthy == 1);
        int samples = 0;
        while (scanf("%d%d%lld%lld%lf%lf%lf%lf%lf%lf", &input.width, &input.height,
                     &input.revision, &input.inputNanos, &input.centerX, &input.centerY,
                     &input.scale, &input.degrees, &expectedX, &expectedY) == 10) {
            assert([run update:layer pixels:CGSizeMake(input.width, input.height)]);
            assert([run submit:input generation:run.generation]);
            ++samples;
        }
        assert(samples == 176);
        input.revision++;
        input.inputNanos++;
        fail = YES;
        assert(![run submit:input generation:run.generation]);
        assert(!owner && failures == 1 && starts == stops && arms == 3);
        assert(![run update:layer pixels:size] && arms == 3);
    }
}
