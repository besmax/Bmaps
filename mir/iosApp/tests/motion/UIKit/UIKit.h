/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import <QuartzCore/QuartzCore.h>

#define UIApplicationDidBecomeActiveNotification @"active"
#define UIApplicationWillResignActiveNotification @"inactive"
#define UIApplicationStateActive 0

@protocol UIApplicationDelegate
@end

@interface UIResponder : NSObject
@end

@interface UIApplication : UIResponder
+ (instancetype)sharedApplication;
@property NSInteger applicationState;
@end

@interface UIScreen : NSObject
+ (instancetype)mainScreen;
@property CGFloat scale;
@property CGRect bounds;
@end

@interface UIWindow : NSObject
- (instancetype)initWithFrame:(CGRect)frame;
- (void)makeKeyAndVisible;
@property(strong) NSObject *rootViewController;
@property(strong) UIScreen *screen;
@end

@interface UIView : UIResponder
+ (Class)layerClass;
- (instancetype)initWithFrame:(CGRect)frame;
- (void)layoutSubviews;
- (void)setNeedsLayout;
- (void)didMoveToWindow;
@property(strong) UIWindow *window;
@property(strong) CALayer *layer;
@property BOOL clipsToBounds, userInteractionEnabled;
@property CGRect bounds;
@end

int UIApplicationMain(int argc, char **argv, NSString *name, NSString *delegate);
