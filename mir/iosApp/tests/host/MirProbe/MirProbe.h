/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import <Foundation/Foundation.h>

@interface MirProbeIosRendererRecovery : NSObject
- (instancetype)initWithDirectory:(NSString *)directory arguments:(NSArray<NSString *> *)arguments;
@property(readonly) BOOL allowed;
@property(readonly) NSString *fatalPath;
- (NSString *)beginAttempt;
- (void)finishAttemptFailed:(BOOL)failed;
- (BOOL)presented;
@end
