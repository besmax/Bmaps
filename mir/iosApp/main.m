/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import <MirProbe/MirProbe.h>
#import <UIKit/UIKit.h>
#if MIR_BGFX
#import "MetalProbeView.h"
#if MIR_M27 && MIR_M26
#import "MetalMotionRun.h"
#import "MetalMotionView.h"
#endif
#if MIR_M24
#import "MetalSceneRun.h"
#import "MetalSceneView.h"
#endif
#endif

@interface ProbeAppDelegate : UIResponder <UIApplicationDelegate>
@property(nonatomic, strong) UIWindow *window;
@end

@implementation ProbeAppDelegate

- (BOOL)application:(UIApplication *)application
        didFinishLaunchingWithOptions:(NSDictionary *)launchOptions {
#if MIR_BGFX
    NSArray<NSString *> *arguments = NSProcessInfo.processInfo.arguments;
#if MIR_M26
    if (!MirMetalPrepare(arguments)) arguments = @[];
    [NSNotificationCenter.defaultCenter addObserver:self selector:@selector(fallback:)
                                               name:MirMetalFallback object:nil];
#endif
#endif
    self.window = [[UIWindow alloc] initWithFrame:UIScreen.mainScreen.bounds];
#if MIR_BGFX
    MirMetalMode mode = MirMetalLaunch(arguments, TARGET_OS_SIMULATOR);
    if (mode != MirMetalDisabled) {
        MetalProbeView *surface = [[MetalProbeView alloc] initWithMode:mode];
        self.window.rootViewController = [MirProbeMetalProbeControllerKt MetalProbeControllerSurface:surface];
    }
#if MIR_M27 && MIR_M26
    else if (MirMetalMotionLaunch(arguments)) {
        MetalMotionView *surface = [[MetalMotionView alloc] initWithFrame:CGRectZero];
        self.window.rootViewController = [MirProbeMetalMotionControllerKt MetalMotionControllerSurface:surface sink:surface];
    }
#endif
#if MIR_M24
    else if (MirMetalSceneLaunch(arguments)) {
        MetalSceneView *surface = [[MetalSceneView alloc] initWithFrame:CGRectZero];
        self.window.rootViewController = [MirProbeMetalSceneControllerKt MetalSceneControllerSurface:surface];
    }
#endif
#endif
    if (!self.window.rootViewController) {
        self.window.rootViewController = [MirProbeProbeControllerKt ProbeController];
    }
    [self.window makeKeyAndVisible];
    return YES;
}

#if MIR_M26
- (void)fallback:(NSNotification *)notification {
    self.window.rootViewController = [MirProbeProbeControllerKt ProbeController];
}
#endif

@end

int main(int argc, char *argv[]) {
    @autoreleasepool {
        return UIApplicationMain(argc, argv, nil, NSStringFromClass(ProbeAppDelegate.class));
    }
}
