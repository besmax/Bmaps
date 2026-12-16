/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "MetalMotionView.h"
#import "MetalMotionRun.h"

@implementation MetalMotionView {
    MetalMotionRun *_run;
    MirMotionSample _sample;
    BOOL _active;
    uint64_t _generation;
    int64_t _revision;
}

+ (Class)layerClass { return MetalMotionLayer.class; }

- (instancetype)initWithFrame:(CGRect)frame {
    self = [super initWithFrame:frame];
    if (self) {
        self.userInteractionEnabled = NO;
        self.clipsToBounds = YES;
        self.layer.cornerRadius = 32;
        _run = [MetalMotionRun new];
        _active = UIApplication.sharedApplication.applicationState == UIApplicationStateActive;
        NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
        [center addObserver:self selector:@selector(activate:) name:UIApplicationDidBecomeActiveNotification object:nil];
        [center addObserver:self selector:@selector(deactivate:) name:UIApplicationWillResignActiveNotification object:nil];
    }
    return self;
}

- (void)activate:(NSNotification *)notification {
    _active = YES;
    [self setNeedsLayout];
}

- (void)deactivate:(NSNotification *)notification {
    _active = NO;
    [_run stop];
}

- (void)didMoveToWindow {
    [super didMoveToWindow];
    if (self.window) {
        [self setNeedsLayout];
    } else {
        _sample = (MirMotionSample){0};
        [_run stop];
    }
}

- (void)layoutSubviews {
    [super layoutSubviews];
    [self drawPendingFrame];
}

- (void)submitFrame:(MirProbeMetalMotionFrame *)frame {
    if (frame.revision <= _sample.revision) return;
    _sample = (MirMotionSample){
        frame.width, frame.height, frame.revision, frame.inputNanos,
        frame.centerX, frame.centerY, frame.scale, frame.degrees, frame.alternate,
    };
    [self drawPendingFrame];
}

- (void)drawPendingFrame {
    if (!self.window || !_active || !_sample.revision) return;
    CGFloat scale = self.window.screen.scale;
    CGSize pixels = MirMetalPixelSize(self.bounds.size, scale);
    if (CGSizeEqualToSize(pixels, CGSizeZero)) {
        [_run stop];
        return;
    }
    // Compose size changes can arrive on either side of UIKit layout.
    if (pixels.width != _sample.width || pixels.height != _sample.height) return;
    MetalMotionLayer *layer = (MetalMotionLayer *)self.layer;
    layer.contentsScale = scale;
    if (![_run update:layer pixels:pixels]) return;
    if (_generation == _run.generation && _revision == _sample.revision) return;
    if ([_run submit:_sample generation:_run.generation]) {
        _generation = _run.generation;
        _revision = _sample.revision;
    }
}

@end
