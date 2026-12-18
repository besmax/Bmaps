/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#define main sampleMain
#import "../main.m"
#undef main
#import "../MetalMotionRun.h"
#import <assert.h>

static int starts, stops, frames;
static BOOL safe;
static UIView *view;
static id<MirProbeMetalMotionSink> sink;
static MirProbeMetalMotionFrame *frame;

@implementation UIResponder
@end
@implementation UIApplication
+ (instancetype)sharedApplication { static UIApplication *app; return app ?: (app = [self new]); }
@end
@implementation UIScreen
+ (instancetype)mainScreen { static UIScreen *screen; return screen ?: (screen = [self new]); }
@end
@implementation UIWindow
- (instancetype)initWithFrame:(CGRect)rect {
    self = [super init];
    if (self) self.screen = UIScreen.mainScreen;
    return self;
}
- (void)makeKeyAndVisible {}
@end
@implementation UIView
+ (Class)layerClass { return CALayer.class; }
- (instancetype)initWithFrame:(CGRect)rect {
    self = [super init];
    if (self) {
        self.layer = [[self.class layerClass] layer];
        self.userInteractionEnabled = YES;
    }
    return self;
}
- (void)layoutSubviews {}
- (void)setNeedsLayout {}
- (void)didMoveToWindow {}
@end
int UIApplicationMain(int argc, char **argv, NSString *name, NSString *delegate) { abort(); }
@implementation MetalProbeView
- (instancetype)initWithMode:(MirMetalMode)mode { abort(); }
@end
@implementation MetalSceneView
@end
@implementation MirProbeMetalProbeControllerKt
+ (NSObject *)MetalProbeControllerSurface:(MetalProbeView *)surface { abort(); }
@end
@implementation MirProbeMetalSceneControllerKt
+ (NSObject *)MetalSceneControllerSurface:(MetalSceneView *)surface { abort(); }
@end
@implementation MirProbeProbeControllerKt
+ (NSObject *)ProbeController { return @"safe"; }
@end
@implementation MirProbeMetalMotionFrame
@end
@implementation MirProbeMetalMotionControllerKt
+ (NSObject *)MetalMotionControllerSurface:(UIView *)surface sink:(id<MirProbeMetalMotionSink>)target {
    view = surface;
    sink = target;
    return @"motion";
}
@end

MirMetalMode MirMetalLaunch(NSArray *arguments, BOOL simulator) { return MirMetalDisabled; }
NSNotificationName const MirMetalFallback = @"fallback";
BOOL MirMetalPrepare(NSArray *arguments) {
    assert([arguments containsObject:@"m27"]);
    safe = [arguments containsObject:@"m26-safe"];
    return !safe;
}
BOOL MirMetalSceneLaunch(NSArray *arguments) { return NO; }
BOOL MirMetalMotionLaunch(NSArray *arguments) { return [arguments containsObject:@"m27"]; }
CGSize MirMetalPixelSize(CGSize points, CGFloat scale) {
    return CGSizeMake(round(points.width * scale), round(points.height * scale));
}
@implementation MetalMotionLayer
@end
@implementation MetalSceneRun
- (BOOL)update:(CAMetalLayer *)layer pixels:(CGSize)pixels {
    assert(view.window && layer == view.layer);
    if (!_generation) _generation = ++starts;
    _layer = layer;
    layer.drawableSize = pixels;
    return YES;
}
- (void)stop { if (_generation) ++stops; _generation = 0; }
- (void)stopAfterFailure { abort(); }
- (BOOL)frame:(uint64_t)value { abort(); }
@end
@implementation MetalMotionRun
- (BOOL)submit:(MirMotionSample)sample generation:(uint64_t)generation {
    assert(generation && generation == self.generation);
    assert(sample.width == self.layer.drawableSize.width && sample.height == self.layer.drawableSize.height);
    assert(sample.inputNanos == frame.inputNanos && sample.revision == frame.revision);
    assert(sample.scale == frame.scale && sample.degrees == frame.degrees);
    assert(sample.centerX == frame.centerX && sample.centerY == frame.centerY && sample.alternate);
    ++frames;
    return YES;
}
@end

int main(void) {
    @autoreleasepool {
        UIScreen.mainScreen.scale = 3;
        ProbeAppDelegate *delegate = [ProbeAppDelegate new];
        [delegate application:UIApplication.sharedApplication didFinishLaunchingWithOptions:nil];
        NSObject *root = delegate.window.rootViewController;
        if (safe) {
            assert([root isEqual:@"safe"] && !view && !starts);
            return 0;
        }
        assert([root isEqual:@"motion"] && view && sink);
        assert(!view.userInteractionEnabled && view.clipsToBounds && view.layer.cornerRadius == 32);
        frame = [MirProbeMetalMotionFrame new];
        frame.width = 600;
        frame.height = 1200;
        frame.revision = 42;
        frame.inputNanos = 123456789;
        frame.centerX = 0.125;
        frame.centerY = -50;
        frame.scale = 1.75;
        frame.degrees = 27;
        frame.alternate = YES;
        [sink submitFrame:frame];
        assert(!starts && !frames);
        view.window = delegate.window;
        view.bounds = CGRectMake(0, 0, 200, 400);
        [view didMoveToWindow];
        [view layoutSubviews];
        [view layoutSubviews];
        assert(starts == 1 && frames == 1);
        view.bounds = CGRectMake(0, 0, 100, 400);
        [view layoutSubviews];
        assert(frames == 1);
        frame = [MirProbeMetalMotionFrame new];
        frame.width = 300;
        frame.height = 1200;
        frame.revision = 43;
        frame.inputNanos = 125000000;
        frame.scale = 1;
        frame.alternate = YES;
        [sink submitFrame:frame];
        assert(frames == 2);
        [NSNotificationCenter.defaultCenter postNotificationName:@"inactive" object:nil];
        [view layoutSubviews];
        assert(stops == 1 && frames == 2);
        [NSNotificationCenter.defaultCenter postNotificationName:@"active" object:nil];
        [view layoutSubviews];
        assert(starts == 2 && frames == 3);
        view.window = nil;
        [view didMoveToWindow];
        assert(stops == 2);
        view.window = delegate.window;
        [view didMoveToWindow];
        [view layoutSubviews];
        assert(frames == 3);
        [NSNotificationCenter.defaultCenter postNotificationName:MirMetalFallback object:nil];
        assert([delegate.window.rootViewController isEqual:@"safe"]);
    }
}
