/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import <Foundation/Foundation.h>
#import <CoreGraphics/CoreGraphics.h>

@class CAMetalLayer;

#if MIR_M26
extern NSNotificationName const MirMetalFallback;
BOOL MirMetalPrepare(NSArray<NSString *> *arguments);
#endif
BOOL MirMetalSceneLaunch(NSArray<NSString *> *arguments);
BOOL MirMetalDualLaunch(NSArray<NSString *> *arguments);
CGSize MirMetalPixelSize(CGSize points, CGFloat scale);

// Each attachment or resize gets fresh counters. A late presented callback retains
// only its generation's evidence, never the view or its next attachment.
@interface MirMetalEvidence : NSObject
@property(nonatomic, readonly) NSUInteger acquired, unavailable, mismatched;
@property(atomic, readonly) NSUInteger presented;
@property(atomic, readonly) double lastPresentedTime;
- (instancetype)initWithWidth:(NSUInteger)width height:(NSUInteger)height;
- (void)retire;
- (void)recordUnavailable;
- (void)recordWidth:(NSUInteger)width height:(NSUInteger)height matchesLayer:(BOOL)matchesLayer;
- (void)recordPresentation:(double)time;
@end

@interface MetalSceneRun : NSObject
@property(nonatomic, readonly) CAMetalLayer *layer;
@property(nonatomic, readonly) uint64_t owner, generation;
@property(nonatomic, readonly) MirMetalEvidence *evidence;
- (BOOL)update:(CAMetalLayer *)layer pixels:(CGSize)pixels;
- (BOOL)frame:(uint64_t)generation;
- (void)stopAfterFailure;
- (void)stop;
@end
