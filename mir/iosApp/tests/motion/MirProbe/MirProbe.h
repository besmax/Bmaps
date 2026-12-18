/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import <UIKit/UIKit.h>
#import "../../../MetalProbeView.h"
#import "../../../MetalSceneView.h"

@interface MirProbeMetalMotionFrame : NSObject
@property int32_t width, height;
@property int64_t revision, inputNanos;
@property double centerX, centerY, scale, degrees;
@property BOOL alternate;
@end

@protocol MirProbeMetalMotionSink
- (void)submitFrame:(MirProbeMetalMotionFrame *)frame;
@end

@interface MirProbeMetalMotionControllerKt : NSObject
+ (NSObject *)MetalMotionControllerSurface:(UIView *)surface sink:(id<MirProbeMetalMotionSink>)sink;
@end

@interface MirProbeProbeControllerKt : NSObject
+ (NSObject *)ProbeController;
@end

@interface MirProbeMetalProbeControllerKt : NSObject
+ (NSObject *)MetalProbeControllerSurface:(MetalProbeView *)surface;
@end

@interface MirProbeMetalSceneControllerKt : NSObject
+ (NSObject *)MetalSceneControllerSurface:(MetalSceneView *)surface;
@end
