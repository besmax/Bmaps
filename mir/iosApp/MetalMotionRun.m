/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "MetalMotionRun.h"
#import <Metal/Metal.h>
#include <mir/raster_sample.h>

BOOL MirMetalMotionLaunch(NSArray<NSString *> *arguments) {
    return [arguments containsObject:@"m27"];
}

@implementation MetalMotionTicket {
    __weak MetalMotionRun *_run;
    mir_bgfx_plan _plan;
    BOOL _transaction, _replay;
}

- (instancetype)initWithRun:(MetalMotionRun *)run plan:(mir_bgfx_plan)plan replay:(BOOL)replay {
    self = [super init];
    if (self) {
        _run = run;
        _evidence = run.evidence;
        _plan = plan;
        _replay = replay;
        _transaction = run.layer.presentsWithTransaction;
    }
    return self;
}

- (NSString *)identityLog {
#if TARGET_OS_IOS && !TARGET_OS_SIMULATOR
    NSString *capability = @"drawableCallback";
#else
    NSString *capability = @"unsupported";
#endif
    return [NSString stringWithFormat:@"backend=Metal generation=%llu submittedRevision=%lld presentation=%@",
        _plan.generation, _plan.camera.revision, capability];
}

- (NSString *)presentationLog:(double)time {
    MetalMotionRun *run = _run;
    if (!isfinite(time) || time <= 0 || time >= (double)INT64_MAX / 1e9 ||
        run.generation != _plan.generation || run.evidence != _evidence ||
        !_evidence.acquired || _evidence.mismatched) return nil;
    int64_t shown = llround(time * 1e9);
    int64_t input = _plan.camera.timestamp_nanos;
    if (shown < input) return nil;
    [_evidence recordPresentation:time];
    NSString *timing = _replay ? @"replay=1" : [NSString stringWithFormat:@"latencyNanos=%lld", shown - input];
    return [NSString stringWithFormat:
        @"M27 Metal generation=%llu revision=%lld presentsWithTransaction=%d "
         "inputNanos=%lld presentedTimeNanos=%lld %@ x=%.3f y=%.3f",
        _plan.generation, _plan.camera.revision, _transaction, input, shown, timing,
        _plan.marker_x, _plan.marker_y];
}

@end

@implementation MetalMotionLayer

- (id<CAMetalDrawable>)nextDrawable {
    id<CAMetalDrawable> drawable = [super nextDrawable];
    MetalMotionTicket *ticket = self.submission;
    if (!ticket) return drawable;
    if (!drawable) {
        [ticket.evidence recordUnavailable];
        return nil;
    }
    id<MTLTexture> texture = drawable.texture;
    BOOL matches = drawable.layer == self && texture.device && texture.device == self.device &&
        texture.pixelFormat == self.pixelFormat;
    [ticket.evidence recordWidth:texture.width height:texture.height matchesLayer:matches];
#if !TARGET_OS_SIMULATOR
    [drawable addPresentedHandler:^(id<MTLDrawable> presented) {
        double time = presented.presentedTime;
        dispatch_async(dispatch_get_main_queue(), ^{
            NSString *log = [ticket presentationLog:time];
            if (log) NSLog(@"%@", log);
        });
    }];
#endif
    return drawable;
}

@end

static BOOL makePlan(MirMotionSample sample, uint64_t generation, BOOL raster, mir_bgfx_plan *plan) {
    if (!isfinite(sample.centerX) || !isfinite(sample.centerY) ||
        fabs(sample.centerX) > UINT16_MAX * 2 || fabs(sample.centerY) > UINT16_MAX * 2) return NO;
    double x = floor(sample.centerX), y = floor(sample.centerY);
    plan->generation = generation;
    plan->scene_revision = 1;
    plan->revision_patch = !raster;
    static dispatch_once_t once;
    static BOOL gpu, base;
    dispatch_once(&once, ^{
        NSArray *args = NSProcessInfo.processInfo.arguments;
        base = [args containsObject:@"base"];
        gpu = !base && [args containsObject:@"gpu"];
    });
    plan->gpu_marker = !raster && gpu;
    plan->base_marker = !raster && base;
    plan->grid_rgb = 0xffffff;
    plan->clip = (mir_bgfx_clip){0, 0, sample.width, sample.height};
    plan->camera = (mir_camera_snapshot){
        .version = MIR_CAMERA_SNAPSHOT_VERSION,
        .revision = sample.revision,
        .timestamp_nanos = sample.inputNanos,
        .center = {(int64_t)x, (int64_t)y, sample.centerX - x, sample.centerY - y},
        .pixels_per_unit = sample.scale,
        .clockwise_degrees = sample.degrees,
    };
    mir_screen_point point;
    if (mir_camera_project(&plan->camera, (mir_plane_point){0}, &point) != MIR_OK) return NO;
    plan->marker_x = (float)(sample.width / 2.0 + point.x);
    plan->marker_y = (float)(sample.height / 2.0 + point.y);
    plan->marker_radius = 10;
    return YES;
}

@implementation MetalMotionRun {
    int _scene;
    uint64_t _submittedGeneration;
    int64_t _revision, _inputNanos;
}

- (instancetype)init {
    self = [super init];
    if (self) {
        NSArray *args = NSProcessInfo.processInfo.arguments;
        if ([args containsObject:@"shared"]) _scene = 3;
        else if ([args containsObject:@"unique"]) _scene = 4;
        else if ([args containsObject:@"track"]) _scene = 5;
        else if ([args containsObject:@"polygon"]) _scene = 6;
        else if ([args containsObject:@"clips"]) _scene = 2;
        else if ([args containsObject:@"raster"]) _scene = 1;
    }
    return self;
}

- (BOOL)submit:(MirMotionSample)sample generation:(uint64_t)generation {
    MetalMotionLayer *layer = (MetalMotionLayer *)self.layer;
    if (!generation || generation != self.generation ||
        !CGSizeEqualToSize(layer.drawableSize, CGSizeMake(sample.width, sample.height))) return NO;
    if (generation == _submittedGeneration &&
        (sample.revision <= _revision || sample.inputNanos < _inputNanos)) return NO;

    mir_bgfx_plan plan = {0};
    if (!makePlan(sample, generation, _scene != 0, &plan)) return NO;
    if (layer.presentsWithTransaction == sample.alternate) layer.presentsWithTransaction = !sample.alternate;
    // The single-threaded coordinator acquires this plan's drawable during submission.
    BOOL replay = _submittedGeneration && _revision == sample.revision && _inputNanos == sample.inputNanos;
    MetalMotionTicket *ticket = [[MetalMotionTicket alloc] initWithRun:self plan:plan replay:replay];
    layer.submission = ticket;
    int status;
    if (_scene > 1) status = mir_marker_sample(self.owner, &plan, _scene);
    else if (_scene == 1) status = mir_raster_sample(self.owner, &plan);
    else status = mir_bgfx_frame(self.owner, &plan, 1);
    layer.submission = nil;
    if (status || self.evidence.mismatched) {
        NSLog(@"M27 Metal generation=%llu status=%d mismatched=%lu", generation, status,
              (unsigned long)self.evidence.mismatched);
        [self stopAfterFailure];
        return NO;
    }
    if (generation != _submittedGeneration || sample.revision % 120 == 0) {
        NSLog(@"M27 Metal %@ transaction=%d acquired=%lu unavailable=%lu", ticket.identityLog,
              layer.presentsWithTransaction, (unsigned long)self.evidence.acquired, (unsigned long)self.evidence.unavailable);
    }
    _submittedGeneration = generation;
    _revision = sample.revision;
    _inputNanos = sample.inputNanos;
    return YES;
}

@end
