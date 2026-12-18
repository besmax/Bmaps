/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import <Foundation/Foundation.h>

typedef NS_ENUM(NSInteger, MirMetalMode) {
    MirMetalDisabled,
    MirMetalLifecycle,
    MirMetalLoss,
};

typedef NS_ENUM(NSInteger, MirMetalSurface) {
    MirMetalPrimary,
    MirMetalSecondary,
};

MirMetalMode MirMetalLaunch(NSArray<NSString *> *arguments, BOOL simulator);

@interface MetalProbeRun : NSObject
- (instancetype)initWithDirectory:(NSString *)directory mode:(MirMetalMode)mode
                            width:(int)width height:(int)height;
- (BOOL)tick:(id (^)(MirMetalSurface))show;
- (void)stop;
@end
