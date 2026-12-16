/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "MetalProbeView.h"
#import <QuartzCore/CAMetalLayer.h>

@interface MetalWindowView : UIView
@end

@implementation MetalWindowView
+ (Class)layerClass { return CAMetalLayer.class; }
@end

@implementation MetalProbeView {
    MirMetalMode _mode;
    CADisplayLink *_link;
    MetalProbeRun *_run;
    CGSize _pixels;
    MetalWindowView *_primary;
    MetalWindowView *_secondary;
}

- (instancetype)initWithMode:(MirMetalMode)mode {
    self = [super initWithFrame:CGRectZero];
    if (self) {
        _mode = mode;
        self.clipsToBounds = YES;
        NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
        [center addObserver:self selector:@selector(active:) name:UIApplicationDidBecomeActiveNotification
                     object:nil];
        [center addObserver:self selector:@selector(inactive:) name:UIApplicationWillResignActiveNotification
                     object:nil];
    }
    return self;
}

- (void)active:(NSNotification *)notification {
    [self setNeedsLayout];
}

- (void)inactive:(NSNotification *)notification {
    [self finish];
}

- (void)didMoveToWindow {
    [super didMoveToWindow];
    if (self.window) [self setNeedsLayout];
    else [self finish];
}

- (void)layoutSubviews {
    [super layoutSubviews];
    if (!self.window || UIApplication.sharedApplication.applicationState != UIApplicationStateActive) return;
    CGFloat scale = self.window.screen.scale;
    CGSize pixels = CGSizeMake(round(CGRectGetWidth(self.bounds) * scale),
                               floor(CGRectGetHeight(self.bounds) * scale / 2));
    if (_run) {
        if (!CGSizeEqualToSize(_pixels, pixels)) [self finish];
        return;
    }
    if (pixels.width < 1 || pixels.height < 1) return;
    _pixels = pixels;
    NSString *directory = [NSHomeDirectory() stringByAppendingPathComponent:@"Library"];
    _run = [[MetalProbeRun alloc] initWithDirectory:directory mode:_mode
                                             width:(int)pixels.width height:(int)pixels.height];
    _link = [CADisplayLink displayLinkWithTarget:self selector:@selector(frame:)];
    _link.preferredFrameRateRange = CAFrameRateRangeMake(30, 30, 30);
    [_link addToRunLoop:NSRunLoop.mainRunLoop forMode:NSRunLoopCommonModes];
}

- (CAMetalLayer *)show:(MirMetalSurface)surface {
    CGFloat scale = self.window.screen.scale;
    CGFloat height = _pixels.height / scale;
    CGFloat y = surface == MirMetalPrimary ? 0 : height;
    MetalWindowView *view = [[MetalWindowView alloc] initWithFrame:
        CGRectMake(0, y, _pixels.width / scale, height)];
    [self addSubview:view];
    CAMetalLayer *layer = (CAMetalLayer *)view.layer;
    layer.contentsScale = scale;
    layer.drawableSize = _pixels;
    layer.presentsWithTransaction = YES;
    if (surface == MirMetalPrimary) {
        [_primary removeFromSuperview];
        [_secondary removeFromSuperview];
        _secondary = nil;
        _primary = view;
    } else {
        _secondary = view;
    }
    return layer;
}

- (void)frame:(CADisplayLink *)link {
    if (!self.window || UIApplication.sharedApplication.applicationState != UIApplicationStateActive) {
        [self finish];
        return;
    }
    BOOL more = [_run tick:^id(MirMetalSurface surface) {
        return [self show:surface];
    }];
    if (!more) [self finish];
}

- (void)finish {
    [_link invalidate];
    _link = nil;
    [_run stop];
}

@end
