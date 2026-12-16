/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "MetalSceneView.h"
#import "MetalSceneRun.h"
#import <Metal/Metal.h>
#import <QuartzCore/CAMetalLayer.h>

@implementation MirSceneLayer

- (id<CAMetalDrawable>)nextDrawable {
    id<CAMetalDrawable> drawable = [super nextDrawable];
    MirMetalEvidence *evidence = self.evidence;
    if (!drawable) {
        [evidence recordUnavailable];
        return nil;
    }
    id<MTLTexture> texture = drawable.texture;
    BOOL matches = drawable.layer == self && texture.device && texture.device == self.device &&
        texture.pixelFormat == self.pixelFormat && self.presentsWithTransaction;
    [evidence recordWidth:texture.width height:texture.height matchesLayer:matches];
#if !TARGET_OS_SIMULATOR
    if (evidence) {
        [drawable addPresentedHandler:^(id<MTLDrawable> presented) {
            [evidence recordPresentation:presented.presentedTime];
        }];
    }
#endif
    return drawable;
}

@end

#if MIR_M25
#import "MetalDualSceneView.h"

@interface MetalSingleSceneView : UIView
@end

@implementation MetalSceneView

- (instancetype)initWithFrame:(CGRect)frame {
    self = [super initWithFrame:frame];
    if (self) {
        BOOL dual = MirMetalDualLaunch(NSProcessInfo.processInfo.arguments);
        self.userInteractionEnabled = dual;
        UIView *content = dual ? [[MetalDualSceneView alloc] initWithFrame:self.bounds]
                               : [[MetalSingleSceneView alloc] initWithFrame:self.bounds];
        content.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
        [self addSubview:content];
    }
    return self;
}

@end

@implementation MetalSingleSceneView
#else
@implementation MetalSceneView
#endif
{
    MetalSceneRun *_run;
    CADisplayLink *_link;
    uint64_t _linkedGeneration;
    NSUInteger _frames;
}

+ (Class)layerClass { return MirSceneLayer.class; }

- (instancetype)initWithFrame:(CGRect)frame {
    self = [super initWithFrame:frame];
    if (self) {
        self.clipsToBounds = YES;
        self.userInteractionEnabled = NO;
        _run = [MetalSceneRun new];
        NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
        [center addObserver:self selector:@selector(activate:) name:UIApplicationDidBecomeActiveNotification object:nil];
        [center addObserver:self selector:@selector(deactivate:) name:UIApplicationWillResignActiveNotification object:nil];
    }
    return self;
}

- (void)activate:(NSNotification *)notification {
    [self setNeedsLayout];
}

- (void)deactivate:(NSNotification *)notification {
    [self withdraw];
}

- (void)didMoveToWindow {
    [super didMoveToWindow];
    if (self.window) [self setNeedsLayout];
    else [self withdraw];
}

- (void)layoutSubviews {
    [super layoutSubviews];
    if (!self.window || UIApplication.sharedApplication.applicationState != UIApplicationStateActive) {
        [self withdraw];
        return;
    }
    CGFloat scale = self.window.screen.scale;
    CGSize pixels = MirMetalPixelSize(self.bounds.size, scale);
    MirSceneLayer *layer = (MirSceneLayer *)self.layer;
    layer.contentsScale = scale;
    if (![_run update:layer pixels:pixels]) {
        [self withdraw];
        return;
    }
    if (_link && _linkedGeneration == _run.generation) return;
    [_link invalidate];
    _linkedGeneration = _run.generation;
    layer.evidence = _run.evidence;
    _frames = 0;
    _link = [CADisplayLink displayLinkWithTarget:self selector:@selector(tick:)];
    [_link addToRunLoop:NSRunLoop.mainRunLoop forMode:NSRunLoopCommonModes];
}

- (void)tick:(CADisplayLink *)link {
    if (link != _link) return;
    if (!self.window || UIApplication.sharedApplication.applicationState != UIApplicationStateActive ||
        ![_run frame:_linkedGeneration]) {
        [self withdraw];
        return;
    }
    ++_frames;
    MirMetalEvidence *evidence = _run.evidence;
    if (_frames == 1 || _frames % 60 == 0 || evidence.mismatched) {
        NSLog(@"M24 Metal generation=%llu submitted=%lu acquired=%lu unavailable=%lu mismatched=%lu "
               "presented=%lu lastPresentedTime=%.6f presentedHandler=%d",
              _linkedGeneration, (unsigned long)_frames, (unsigned long)evidence.acquired,
              (unsigned long)evidence.unavailable, (unsigned long)evidence.mismatched,
              (unsigned long)evidence.presented, evidence.lastPresentedTime, !TARGET_OS_SIMULATOR);
    }
    if (evidence.mismatched) [self withdraw];
}

- (void)withdraw {
    [_link invalidate];
    _link = nil;
    [_run stop];
    ((MirSceneLayer *)self.layer).evidence = nil;
    _linkedGeneration = 0;
}

@end
