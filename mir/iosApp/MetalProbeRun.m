/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#import "MetalProbeRun.h"
#import <mir/probe.h>

MirMetalMode MirMetalLaunch(NSArray<NSString *> *arguments, BOOL simulator) {
    if (![arguments containsObject:@"m19"]) return MirMetalDisabled;
    if (![arguments containsObject:@"m19-loss"]) return MirMetalLifecycle;
    return simulator ? MirMetalLoss : MirMetalDisabled;
}

typedef NS_ENUM(NSInteger, Phase) { Attach, Replace, Add, Restart, Done };

@implementation MetalProbeRun {
    NSString *_directory;
    MirMetalMode _mode;
    int _width;
    int _height;
    Phase _phase;
    int _remaining;
    BOOL _running;
    NSMutableArray *_layers;
}

- (instancetype)initWithDirectory:(NSString *)directory mode:(MirMetalMode)mode
                            width:(int)width height:(int)height {
    self = [super init];
    if (self) {
        _directory = [directory copy];
        _mode = mode;
        _width = width;
        _height = height;
        _layers = [NSMutableArray array];
    }
    return self;
}

- (void)shutdown {
    if (_running) {
        mir_probe_stop();
        _running = NO;
        NSLog(@"M19 Metal stopped");
    }
    // bgfx can still refer to the first swap chain after replacement.
    [_layers removeAllObjects];
}

- (void)stop {
    _phase = Done;
    [self shutdown];
}

- (unsigned long long)markerSize:(NSString *)name {
    NSString *path = [_directory stringByAppendingPathComponent:name];
    return [[NSFileManager.defaultManager attributesOfItemAtPath:path error:NULL] fileSize];
}

- (BOOL)beginPhase:(id (^)(MirMetalSurface))show {
    if (_phase == Restart) [self shutdown];
    id layer = show(_phase == Add ? MirMetalSecondary : MirMetalPrimary);
    if (!layer) return NO;
    [_layers addObject:layer];
    void *window = (__bridge void *)layer;
    int status;
    switch (_phase) {
        case Attach:
        case Restart:
            NSLog(@"M19 Metal previous initBytes=%llu fatalBytes=%llu",
                  [self markerSize:@"mir-probe.init"], [self markerSize:@"mir-probe.fatal"]);
            status = mir_probe_start(_directory.fileSystemRepresentation, 3, window, _width, _height);
            _running = status == 0;
            break;
        case Replace:
            status = mir_probe_replace(window, _width, _height);
            break;
        case Add:
            status = mir_probe_add(window, _width, _height);
            break;
        case Done:
            return NO;
    }
    NSLog(@"M19 Metal %@ %dx%d status=%d", @[@"start", @"replace", @"add", @"restart"][_phase],
          _width, _height, status);
    _remaining = 30;
    return status == 0;
}

- (BOOL)tick:(id (^)(MirMetalSurface))show {
    if (_phase == Done || _mode == MirMetalDisabled) return NO;
    if (_remaining == 0 && ![self beginPhase:show]) {
        [self stop];
        return NO;
    }
    int status = mir_probe_frame();
    if (status != 0) {
        NSLog(@"M19 Metal frame failed status=%d", status);
        [self stop];
        return NO;
    }
    if (--_remaining > 0) return YES;
#if TARGET_OS_SIMULATOR || TARGET_OS_OSX
    if (_mode == MirMetalLoss) {
        NSLog(@"M19 Metal injecting device loss");
        mir_probe_loss();
        NSLog(@"M19 Metal unexpected return after loss");
        [self stop];
        return NO;
    }
#endif
    if (_phase == Restart) {
        [self stop];
        NSLog(@"M19 Metal lifecycle complete");
        return NO;
    }
    ++_phase;
    return YES;
}

@end
