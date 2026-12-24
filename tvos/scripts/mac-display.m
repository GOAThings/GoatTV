// Um ecrã a fingir para o CI: o dos Macs do GitHub tem 1024x768, e a janela da app não cabe lá. Fica aberto (e passa a ser o
// ecrã principal) enquanto este processo correr. Usa o CGVirtualDisplay do CoreGraphics, que não é público (os testes do
// Chromium fazem o mesmo): só para as imagens, a app nunca lhe toca.
// Uso: mac-display <largura> <altura> [2 para um ecrã Retina]
#import <CoreGraphics/CoreGraphics.h>
#import <Foundation/Foundation.h>

@interface CGVirtualDisplayMode : NSObject
- (instancetype)initWithWidth:(unsigned int)width height:(unsigned int)height refreshRate:(double)rate;
@end

@interface CGVirtualDisplaySettings : NSObject
@property(nonatomic) unsigned int hiDPI;
@property(retain, nonatomic) NSArray *modes;
@end

@interface CGVirtualDisplayDescriptor : NSObject
@property(retain, nonatomic) dispatch_queue_t queue;
@property(retain, nonatomic) NSString *name;
@property(nonatomic) CGPoint whitePoint, redPrimary, greenPrimary, bluePrimary;
@property(nonatomic) unsigned int maxPixelsWide, maxPixelsHigh, serialNum, productID, vendorID;
@property(nonatomic) CGSize sizeInMillimeters;
@end

@interface CGVirtualDisplay : NSObject
@property(readonly, nonatomic) unsigned int displayID;
- (instancetype)initWithDescriptor:(CGVirtualDisplayDescriptor *)descriptor;
- (BOOL)applySettings:(CGVirtualDisplaySettings *)settings;
@end

int main(int argc, const char *argv[]) {
    @autoreleasepool {
        if (argc < 3) return 2;
        unsigned int width = atoi(argv[1]), height = atoi(argv[2]), scale = argc > 3 ? atoi(argv[3]) : 1;
        if (!NSClassFromString(@"CGVirtualDisplay")) {
            fprintf(stderr, "no virtual displays on this system\n");
            return 1;
        }
        CGDirectDisplayID before = CGMainDisplayID();
        CGVirtualDisplayDescriptor *descriptor = [NSClassFromString(@"CGVirtualDisplayDescriptor") new];
        descriptor.queue = dispatch_get_main_queue();
        descriptor.name = @"CI";
        descriptor.whitePoint = CGPointMake(0.3125, 0.3291);
        descriptor.redPrimary = CGPointMake(0.6797, 0.3203);
        descriptor.greenPrimary = CGPointMake(0.2559, 0.6983);
        descriptor.bluePrimary = CGPointMake(0.1494, 0.0557);
        descriptor.maxPixelsWide = width * scale;
        descriptor.maxPixelsHigh = height * scale;
        descriptor.sizeInMillimeters = CGSizeMake(width * 0.2, height * 0.2);
        descriptor.serialNum = 1;
        descriptor.productID = 1;
        descriptor.vendorID = 505;
        static CGVirtualDisplay *display;
        display = [[NSClassFromString(@"CGVirtualDisplay") alloc] initWithDescriptor:descriptor];
        CGVirtualDisplaySettings *settings = [NSClassFromString(@"CGVirtualDisplaySettings") new];
        settings.hiDPI = scale > 1 ? 1 : 0;
        settings.modes = @[ [[NSClassFromString(@"CGVirtualDisplayMode") alloc] initWithWidth:width height:height refreshRate:60] ];
        if (!display || ![display applySettings:settings]) {
            fprintf(stderr, "the virtual display was refused\n");
            return 1;
        }
        // Passa a ser o principal: é nele que as janelas abrem.
        CGDisplayConfigRef change;
        if (CGBeginDisplayConfiguration(&change) == kCGErrorSuccess) {
            CGConfigureDisplayOrigin(change, display.displayID, 0, 0);
            if (before != display.displayID) CGConfigureDisplayOrigin(change, before, (int32_t)width, 0);
            CGCompleteDisplayConfiguration(change, kCGConfigureForSession);
        }
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, NSEC_PER_SEC), dispatch_get_main_queue(), ^{
            CGDirectDisplayID now = CGMainDisplayID();
            CGDisplayModeRef mode = CGDisplayCopyDisplayMode(now);
            printf("main display %u: %zux%zu, %zux%zu pixels\n", now, CGDisplayModeGetWidth(mode), CGDisplayModeGetHeight(mode),
                   CGDisplayModeGetPixelWidth(mode), CGDisplayModeGetPixelHeight(mode));
            fflush(stdout);
            CGDisplayModeRelease(mode);
        });
        dispatch_main();
    }
}
