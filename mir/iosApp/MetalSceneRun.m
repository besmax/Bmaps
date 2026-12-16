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
}

- (instancetype)initWithWidth:(NSUInteger)width height:(NSUInteger)height {
    self = [super init];
    if (self) {
        _width = width;
        _height = height;
    }
    return self;
}

- (void)recordUnavailable { ++_unavailable; }

- (void)recordWidth:(NSUInteger)width height:(NSUInteger)height matchesLayer:(BOOL)matchesLayer {
    ++_acquired;
    if (width != _width || height != _height || !matchesLayer) ++_mismatched;
}

- (void)recordPresentation:(double)time {
    if (isfinite(time) && time > 0) {
        @synchronized (self) {
            ++_presented;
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
}

- (BOOL)update:(CAMetalLayer *)layer pixels:(CGSize)pixels {
    if (!layer || !CGSizeEqualToSize(MirMetalPixelSize(pixels, 1), pixels) || CGSizeEqualToSize(pixels, CGSizeZero)) {
        [self stop];
        return NO;
    }
    if (_layer != layer) [self stop];
    if (_generation && CGSizeEqualToSize(pixels, _size)) return YES;

    layer.presentsWithTransaction = YES;
    layer.drawableSize = pixels;
    uint64_t next = 0;
    int status;
    if (_owner) {
        status = mir_bgfx_resize(_owner, _generation, (int)pixels.width, (int)pixels.height, &next);
    } else {
        status = mir_bgfx_start(MIR_BGFX_METAL, (__bridge void *)layer, (int)pixels.width, (int)pixels.height, &next);
        if (!status) _owner = next;
    }
    NSLog(@"M24 Metal surface %gx%g owner=%llu generation=%llu status=%d",
          pixels.width, pixels.height, _owner, next, status);
    if (status) {
        [self stop];
        return NO;
    }
    _layer = layer;
    _size = pixels;
    _generation = next;
    _evidence = [[MirMetalEvidence alloc] initWithWidth:(NSUInteger)pixels.width height:(NSUInteger)pixels.height];
    return YES;
}

- (BOOL)frame:(uint64_t)generation {
    if (!generation || generation != _generation) return NO;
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
        [self stop];
    }
    return status == 0;
}

- (void)stop {
    if (!_owner) return;
    int status = mir_bgfx_stop(_owner);
    NSLog(@"M24 Metal stop owner=%llu generation=%llu status=%d", _owner, _generation, status);
    if (status) return;
    _owner = 0;
    _generation = 0;
    _layer = nil;
    _evidence = nil;
}

@end
