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
    self.window = [[UIWindow alloc] initWithFrame:UIScreen.mainScreen.bounds];
#if MIR_BGFX
    MirMetalMode mode = MirMetalLaunch(NSProcessInfo.processInfo.arguments, TARGET_OS_SIMULATOR);
    if (mode != MirMetalDisabled) {
        MetalProbeView *surface = [[MetalProbeView alloc] initWithMode:mode];
        self.window.rootViewController = [MirProbeMetalProbeControllerKt MetalProbeControllerSurface:surface];
    }
#if MIR_M24
    else if (MirMetalSceneLaunch(NSProcessInfo.processInfo.arguments)) {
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

@end

int main(int argc, char *argv[]) {
    @autoreleasepool {
        return UIApplicationMain(argc, argv, nil, NSStringFromClass(ProbeAppDelegate.class));
    }
}
