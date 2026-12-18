/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "MetalDualSceneRun.h"
#import <QuartzCore/QuartzCore.h>
#import <mir/bgfx_coordinator.h>

typedef struct {
    CGSize size;
    CGPoint position;
    int64_t revision, timestamp;
} MapScene;

static BOOL validSize(CGSize size) {
    return !CGSizeEqualToSize(size, CGSizeZero) && CGSizeEqualToSize(MirMetalPixelSize(size, 1), size);
}

static mir_bgfx_clip mapClip(CGSize size, BOOL secondary) {
    int width = (int)size.width, height = (int)size.height;
    int x = secondary ? 0 : width / 10;
    int y = secondary ? height / 10 : 0;
    return (mir_bgfx_clip){x, y, width - 2 * x, height - 2 * y};
}

static mir_bgfx_plan mapPlan(MapScene scene, BOOL secondary, uint64_t generation) {
    mir_bgfx_plan plan = {0};
    plan.generation = generation;
    plan.scene_revision = scene.revision + 1;
    plan.grid_rgb = secondary ? 0xffb875 : 0x86caff;
    plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    plan.camera.pixels_per_unit = secondary ? 1.5 : 1;
    plan.camera.revision = scene.revision;
    plan.camera.timestamp_nanos = scene.timestamp;
    plan.camera.center.tile_x = lround((scene.position.x - 0.5) * 64);
    plan.camera.center.tile_y = lround((scene.position.y - 0.5) * 64);
    plan.clip = mapClip(scene.size, secondary);
    plan.marker_x = scene.position.x * scene.size.width;
    plan.marker_y = scene.position.y * scene.size.height;
    plan.marker_radius = 12;
    return plan;
}

@implementation MetalDualSceneRun {
    MetalSceneRun *_primary;
    CAMetalLayer *_secondary;
    MapScene _first, _second;
}

- (instancetype)init {
    self = [super init];
    if (self) {
        _primary = [MetalSceneRun new];
        _first.position = _second.position = CGPointMake(0.5, 0.5);
    }
    return self;
}

- (uint64_t)primaryGeneration { return _primary.generation; }
- (MirMetalEvidence *)primaryEvidence { return _primary.evidence; }

- (void)clearSecondary {
    _secondary = nil;
    _secondaryGeneration = 0;
    [_secondaryEvidence retire];
    _secondaryEvidence = nil;
}

- (void)stop {
    [self finish:NO];
}

- (void)finish:(BOOL)failed {
    [_secondaryEvidence retire];
    _secondaryGeneration = 0;
    if (failed) [_primary stopAfterFailure];
    else [_primary stop];
    if (!_primary.owner) [self clearSecondary];
}

- (BOOL)update:(CAMetalLayer *)primary pixels:(CGSize)first
     secondary:(CAMetalLayer *)secondary pixels:(CGSize)second {
    if (!primary || !validSize(first) || primary == secondary || (secondary && !validSize(second))) {
        [self stop];
        return NO;
    }
    // Changing the primary handle retires every generation owned by that session.
    if (_primary.owner && (!_primary.generation || _primary.layer != primary)) {
        [self stop];
        if (_primary.owner) return NO;
    }
    if (![_primary update:primary pixels:first]) {
        [self stop];
        return NO;
    }
    _first.size = first;
    int status = [self updateSecondary:secondary pixels:second];
    if (status) {
        NSLog(@"M25 Metal secondary update status=%d", status);
        [self finish:YES];
    }
    return status == MIR_BGFX_OK;
}

- (int)updateSecondary:(CAMetalLayer *)layer pixels:(CGSize)size {
    if (_secondary && _secondary != layer) {
        int status = mir_bgfx_remove(_primary.owner, _secondaryGeneration);
        if (status) return status;
        [self clearSecondary];
    }
    if (!layer || (_secondary && CGSizeEqualToSize(size, _second.size))) return MIR_BGFX_OK;

    layer.presentsWithTransaction = YES;
    layer.drawableSize = size;
    uint64_t next = 0;
    int width = (int)size.width, height = (int)size.height;
    int status = _secondary
        ? mir_bgfx_resize(_primary.owner, _secondaryGeneration, width, height, &next)
        : mir_bgfx_add(_primary.owner, (__bridge void *)layer, width, height, &next);
    if (status) return status;
    _secondary = layer;
    _secondaryGeneration = next;
    _second.size = size;
    [_secondaryEvidence retire];
    _secondaryEvidence = [[MirMetalEvidence alloc] initWithWidth:width height:height];
    return MIR_BGFX_OK;
}

- (BOOL)touch:(CGPoint)pixel secondary:(BOOL)secondary generation:(uint64_t)generation {
    if (!generation || generation != (secondary ? _secondaryGeneration : _primary.generation)) return NO;
    MapScene *scene = secondary ? &_second : &_first;
    mir_bgfx_clip clip = mapClip(scene->size, secondary);
    if (!(pixel.x >= clip.x && pixel.x < clip.x + clip.width &&
          pixel.y >= clip.y && pixel.y < clip.y + clip.height)) return NO;
    scene->position = CGPointMake(pixel.x / scene->size.width, pixel.y / scene->size.height);
    scene->revision++;
    scene->timestamp = (int64_t)(CACurrentMediaTime() * 1e9);
    return YES;
}

- (BOOL)frame:(uint64_t)primary secondary:(uint64_t)secondary {
    if (!primary || primary != _primary.generation || secondary != _secondaryGeneration) return NO;
    mir_bgfx_plan plans[] = {mapPlan(_first, NO, primary), mapPlan(_second, YES, secondary)};
    int status = mir_bgfx_frame(_primary.owner, plans, secondary ? 2 : 1);
    if (status) {
        NSLog(@"M25 Metal frame generations=%llu,%llu status=%d", primary, secondary, status);
        [self finish:YES];
    }
    return status == MIR_BGFX_OK;
}

@end
