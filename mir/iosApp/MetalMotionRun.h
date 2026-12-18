/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "MetalSceneRun.h"
#import <QuartzCore/CAMetalLayer.h>
#import <mir/bgfx_coordinator.h>

BOOL MirMetalMotionLaunch(NSArray<NSString *> *arguments);

typedef struct {
    int32_t width, height;
    int64_t revision, inputNanos;
    double centerX, centerY, scale, degrees;
    BOOL alternate;
} MirMotionSample;

@interface MetalMotionTicket : NSObject
@property(nonatomic, readonly) MirMetalEvidence *evidence;
@property(nonatomic, readonly) NSString *identityLog;
- (NSString *)presentationLog:(double)time;
@end

@interface MetalMotionLayer : CAMetalLayer
@property(nonatomic, strong) MetalMotionTicket *submission;
@end

@interface MetalMotionRun : MetalSceneRun
- (BOOL)submit:(MirMotionSample)sample generation:(uint64_t)generation;
@end
