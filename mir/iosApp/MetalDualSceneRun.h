/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "MetalSceneRun.h"

@interface MetalDualSceneRun : NSObject
@property(nonatomic, readonly) uint64_t primaryGeneration, secondaryGeneration;
@property(nonatomic, readonly) MirMetalEvidence *primaryEvidence, *secondaryEvidence;

- (BOOL)update:(CAMetalLayer *)primary pixels:(CGSize)first
     secondary:(CAMetalLayer *)secondary pixels:(CGSize)second;
- (BOOL)touch:(CGPoint)pixel secondary:(BOOL)secondary generation:(uint64_t)generation;
- (BOOL)frame:(uint64_t)primary secondary:(uint64_t)secondary;
- (void)stop;
@end
