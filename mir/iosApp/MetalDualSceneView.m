/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "MetalDualSceneView.h"
#import "MetalDualSceneRun.h"
#import "MetalSceneView.h"

@interface MetalMapView : UIView
@property(nonatomic) BOOL inset;
@property(nonatomic, readonly) MirSceneLayer *metal;
@property(nonatomic) uint64_t generation;
@property(nonatomic, copy) BOOL (^route)(CGPoint pixel, uint64_t generation);
@end

@implementation MetalMapView {
    uint64_t _touchGeneration;
}

+ (Class)layerClass { return MirSceneLayer.class; }
- (MirSceneLayer *)metal { return (MirSceneLayer *)self.layer; }

- (BOOL)routeTouch:(UITouch *)touch {
    CGPoint point = [touch locationInView:self];
    CGFloat scale = self.metal.contentsScale;
    return self.route(CGPointMake(point.x * scale, point.y * scale), _touchGeneration);
}

- (void)touchesBegan:(NSSet<UITouch *> *)touches withEvent:(UIEvent *)event {
    _touchGeneration = self.generation;
    UITouch *touch = touches.anyObject;
    if (![self routeTouch:touch]) {
        _touchGeneration = 0;
    } else if (touch.tapCount == 2) {
        self.inset = !self.inset;
        [self.superview setNeedsLayout];
    }
}

- (void)touchesMoved:(NSSet<UITouch *> *)touches withEvent:(UIEvent *)event {
    if (_touchGeneration) [self routeTouch:touches.anyObject];
}

- (BOOL)gestureRecognizerShouldBegin:(UIGestureRecognizer *)recognizer {
    return _touchGeneration && _touchGeneration == self.generation;
}

- (CGSize)layoutIn:(CGRect)area scale:(CGFloat)scale {
    self.frame = self.inset ? CGRectInset(area, area.size.width / 8, area.size.height / 8) : area;
    self.metal.contentsScale = scale;
    return MirMetalPixelSize(self.bounds.size, scale);
}

- (void)report:(NSString *)name {
    MirMetalEvidence *evidence = self.metal.evidence;
    NSLog(@"M25 Metal %@ generation=%llu acquired=%lu unavailable=%lu mismatched=%lu "
           "presented=%lu lastPresentedTime=%.6f presentedHandler=%d",
          name, self.generation, (unsigned long)evidence.acquired, (unsigned long)evidence.unavailable,
          (unsigned long)evidence.mismatched, (unsigned long)evidence.presented,
          evidence.lastPresentedTime, !TARGET_OS_SIMULATOR);
}

@end

@implementation MetalDualSceneView {
    MetalDualSceneRun *_run;
    MetalMapView *_first, *_second;
    CADisplayLink *_link;
    NSUInteger _frames;
}

- (instancetype)initWithFrame:(CGRect)frame {
    self = [super initWithFrame:frame];
    if (self) {
        self.clipsToBounds = YES;
        _run = [MetalDualSceneRun new];
        _first = [self makeMap:NO];
        _second = [self makeMap:YES];
        NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
        [center addObserver:self selector:@selector(activate:) name:UIApplicationDidBecomeActiveNotification object:nil];
        [center addObserver:self selector:@selector(deactivate:) name:UIApplicationWillResignActiveNotification object:nil];
    }
    return self;
}

- (MetalMapView *)makeMap:(BOOL)secondary {
    MetalMapView *map = [[MetalMapView alloc] initWithFrame:CGRectZero];
    map.clipsToBounds = YES;
    MetalDualSceneRun *run = _run;
    map.route = ^BOOL(CGPoint pixel, uint64_t generation) {
        return [run touch:pixel secondary:secondary generation:generation];
    };
    [map addGestureRecognizer:[[UILongPressGestureRecognizer alloc] initWithTarget:self action:@selector(reattach:)]];
    [self addSubview:map];
    return map;
}

- (void)reattach:(UILongPressGestureRecognizer *)press {
    if (press.state != UIGestureRecognizerStateBegan) return;
    MetalMapView *old = (MetalMapView *)press.view;
    if (old != _first && old != _second) return;
    BOOL secondary = old == _second;
    MetalMapView *replacement = [self makeMap:secondary];
    replacement.inset = old.inset;
    if (secondary) _second = replacement;
    else _first = replacement;
    [old removeFromSuperview];
    [self setNeedsLayout];
    [self layoutIfNeeded];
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

- (BOOL)active {
    return self.window && UIApplication.sharedApplication.applicationState == UIApplicationStateActive;
}

- (void)layoutSubviews {
    [super layoutSubviews];
    if (![self active]) {
        [self withdraw];
        return;
    }
    CGFloat scale = self.window.screen.scale;
    CGRect top, bottom;
    CGRectDivide(self.bounds, &top, &bottom, floor(self.bounds.size.height * scale / 2) / scale, CGRectMinYEdge);
    CGSize first = [_first layoutIn:top scale:scale];
    CGSize second = [_second layoutIn:bottom scale:scale];
    if (![_run update:_first.metal pixels:first secondary:_second.metal pixels:second]) {
        [self withdraw];
        return;
    }
    if (_link && _first.generation == _run.primaryGeneration && _second.generation == _run.secondaryGeneration) return;
    [_link invalidate];
    _first.generation = _run.primaryGeneration;
    _second.generation = _run.secondaryGeneration;
    _first.metal.evidence = _run.primaryEvidence;
    _second.metal.evidence = _run.secondaryEvidence;
    _frames = 0;
    _link = [CADisplayLink displayLinkWithTarget:self selector:@selector(tick:)];
    [_link addToRunLoop:NSRunLoop.mainRunLoop forMode:NSRunLoopCommonModes];
}

- (void)tick:(CADisplayLink *)link {
    if (_link != link) return;
    if (![self active] || ![_run frame:_first.generation secondary:_second.generation]) {
        [self withdraw];
        return;
    }
    BOOL mismatch = _run.primaryEvidence.mismatched || _run.secondaryEvidence.mismatched;
    ++_frames;
    if (_frames == 1 || _frames % 60 == 0 || mismatch) {
        [_first report:@"top"];
        [_second report:@"bottom"];
    }
    if (mismatch) [self withdraw];
}

- (void)withdraw {
    [_link invalidate];
    _link = nil;
    [_run stop];
    _first.generation = _second.generation = 0;
    _first.metal.evidence = _second.metal.evidence = nil;
}

@end
