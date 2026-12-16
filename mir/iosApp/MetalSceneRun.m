/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "MetalSceneRun.h"
#import <QuartzCore/CAMetalLayer.h>
#import <mir/bgfx_coordinator.h>

#if MIR_M26
#import <MirProbe/MirProbe.h>

int mir_bgfx_arm(const char *absolute_path, const char *token);
NSNotificationName const MirMetalFallback = @"MirMetalFallback";
static MirProbeIosRendererRecovery *recovery;
static BOOL fallbackQueued;

static void selectFallback(void) {
    if (fallbackQueued) return;
    fallbackQueued = YES;
    // Finish unwinding layout or display-link callbacks before replacing the scene.
    dispatch_async(dispatch_get_main_queue(), ^{
        [NSNotificationCenter.defaultCenter postNotificationName:MirMetalFallback object:nil];
    });
}

static void finishAttempt(BOOL failed) {
    [recovery finishAttemptFailed:failed];
    if (!recovery.allowed) selectFallback();
}

BOOL MirMetalPrepare(NSArray<NSString *> *arguments) {
    if (!recovery) {
        NSString *directory = [NSHomeDirectory() stringByAppendingPathComponent:@"Library"];
        recovery = [[MirProbeIosRendererRecovery alloc] initWithDirectory:directory arguments:arguments];
        NSLog(@"M26 Metal allowed=%d", recovery.allowed);
    }
    return recovery.allowed;
}

static BOOL armAttempt(void) {
    NSString *token = [recovery beginAttempt];
    if (!token) {
        if (recovery && !recovery.allowed) selectFallback();
        return NO;
    }
    int status = mir_bgfx_arm(recovery.fatalPath.fileSystemRepresentation, token.UTF8String);
    if (!status) return YES;
    NSLog(@"M26 Metal arm status=%d", status);
    finishAttempt(YES);
    return NO;
}
#endif

BOOL MirMetalSceneLaunch(NSArray<NSString *> *arguments) {
#if MIR_M24 && !MIR_M25
    return [arguments containsObject:@"m24"];
#else
    return [arguments containsObject:@"m24"] || MirMetalDualLaunch(arguments);
#endif
}

BOOL MirMetalDualLaunch(NSArray<NSString *> *arguments) {
    return [arguments containsObject:@"m25"];
}

CGSize MirMetalPixelSize(CGSize points, CGFloat scale) {
    CGSize size = CGSizeMake(round(points.width * scale), round(points.height * scale));
    if (!isfinite(scale) || scale <= 0 ||
        !(size.width >= 1 && size.width <= UINT16_MAX && size.height >= 1 && size.height <= UINT16_MAX)) {
        return CGSizeZero;
    }
    return size;
}

@implementation MirMetalEvidence {
    NSUInteger _width, _height;
    BOOL _retired;
}

- (instancetype)initWithWidth:(NSUInteger)width height:(NSUInteger)height {
    self = [super init];
    if (self) {
        _width = width;
        _height = height;
    }
    return self;
}

- (void)retire { _retired = YES; }

- (void)recordUnavailable { ++_unavailable; }

- (void)recordWidth:(NSUInteger)width height:(NSUInteger)height matchesLayer:(BOOL)matchesLayer {
    ++_acquired;
    if (width != _width || height != _height || !matchesLayer) ++_mismatched;
}

- (void)recordPresentation:(double)time {
    if (isfinite(time) && time > 0) {
        @synchronized (self) {
            ++_presented;
#if MIR_M26
            if (_presented == 1) {
                // Drawable callbacks may race a main-thread resize or owner replacement.
                dispatch_async(dispatch_get_main_queue(), ^{
                    if (!self->_retired && self.acquired && !self.mismatched && ![recovery presented]) {
                        NSLog(@"M26 Metal presentation persistence failed");
                    }
                });
            }
#endif
            _lastPresentedTime = MAX(_lastPresentedTime, time);
        }
    }
}

@synthesize presented = _presented, lastPresentedTime = _lastPresentedTime;

- (NSUInteger)presented { @synchronized (self) { return _presented; } }
- (double)lastPresentedTime { @synchronized (self) { return _lastPresentedTime; } }

@end

@implementation MetalSceneRun {
    CGSize _size;
    BOOL _stopping, _failed;
}

- (BOOL)update:(CAMetalLayer *)layer pixels:(CGSize)pixels {
    if (!layer || !CGSizeEqualToSize(MirMetalPixelSize(pixels, 1), pixels) || CGSizeEqualToSize(pixels, CGSizeZero)) {
        [self stop];
        return NO;
    }
    if (_stopping || _layer != layer) [self stop];
    if (_stopping) return NO;
    if (_generation && CGSizeEqualToSize(pixels, _size)) return YES;

    layer.presentsWithTransaction = YES;
    layer.drawableSize = pixels;
    uint64_t next = 0;
    int status;
    if (_owner) {
        status = mir_bgfx_resize(_owner, _generation, (int)pixels.width, (int)pixels.height, &next);
    } else {
#if MIR_M26
        if (!armAttempt()) return NO;
#endif
        status = mir_bgfx_start(MIR_BGFX_METAL, (__bridge void *)layer, (int)pixels.width, (int)pixels.height, &next);
        if (!status) _owner = next;
#if MIR_M26
        else finishAttempt(YES);
#endif
    }
    NSLog(@"M24 Metal surface %gx%g owner=%llu generation=%llu status=%d",
          pixels.width, pixels.height, _owner, next, status);
    if (status) {
        [self stopAfterFailure];
        return NO;
    }
    _layer = layer;
    _size = pixels;
    _generation = next;
    [_evidence retire];
    _evidence = [[MirMetalEvidence alloc] initWithWidth:(NSUInteger)pixels.width height:(NSUInteger)pixels.height];
    return YES;
}

- (BOOL)frame:(uint64_t)generation {
    if (_stopping || !generation || generation != _generation) return NO;
    mir_bgfx_plan plan = {0};
    plan.generation = generation;
    plan.scene_revision = 1;
    plan.grid_rgb = 0xffffff;
    plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    plan.camera.pixels_per_unit = 1;
    plan.clip.width = (int)_size.width;
    plan.clip.height = (int)_size.height;
    plan.marker_x = (float)(_size.width / 2);
    plan.marker_y = (float)(_size.height / 2);
    plan.marker_radius = 12;
    int status = mir_bgfx_frame(_owner, &plan, 1);
    if (status) {
        NSLog(@"M24 Metal frame generation=%llu status=%d", generation, status);
        [self stopAfterFailure];
    }
    return status == 0;
}

- (void)stopAfterFailure {
    if (_owner) _failed = YES;
    [self stop];
}

- (void)stop {
    if (!_owner) return;
    _stopping = YES;
    [_evidence retire];
    int status = mir_bgfx_stop(_owner);
    NSLog(@"M24 Metal stop owner=%llu generation=%llu status=%d", _owner, _generation, status);
    _generation = 0;
    if (status) return;
#if MIR_M26
    finishAttempt(_failed);
#endif
    _stopping = _failed = NO;
    _owner = 0;
    _layer = nil;
    _evidence = nil;
}

@end
