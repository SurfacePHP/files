#import "SurfaceApplePlugin.h"

#if TARGET_OS_IOS
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>
@interface SurfaceDocumentPicker : NSObject <UIDocumentPickerDelegate>
@property(copy) SurfaceCompletion completion;
@end
static SurfaceDocumentPicker *activePicker;

@implementation SurfaceDocumentPicker
- (void)documentPickerWasCancelled:(UIDocumentPickerViewController *)controller
{
    self.completion(nil, nil);
    activePicker = nil;
}
- (void)documentPicker:(UIDocumentPickerViewController *)controller didPickDocumentsAtURLs:(NSArray<NSURL *> *)urls
{
    NSURL *url = urls.firstObject;
    SurfaceCompletion finish = self.completion;
    activePicker = nil;
    if (!url) { finish(nil, @"No document selected"); return; }
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        BOOL scoped = [url startAccessingSecurityScopedResource];
        NSError *error = nil;
        NSFileHandle *file = [NSFileHandle fileHandleForReadingFromURL:url error:&error];
        NSMutableData *data = file ? [NSMutableData new] : nil;
        while (file && !error && data.length <= 1048576) {
            NSData *chunk = [file readDataUpToLength:MIN(65536, 1048577 - data.length) error:&error];
            if (chunk.length == 0) break;
            [data appendData:chunk];
        }
        [file closeFile];
        UTType *type = nil;
        [url getResourceValue:&type forKey:NSURLContentTypeKey error:NULL];
        if (scoped) [url stopAccessingSecurityScopedResource];
        if (error || !data) finish(nil, @"Cannot read selected document");
        else if (data.length > 1048576) finish(nil, @"Document exceeds 1 MiB");
        else finish(@{@"base64": [data base64EncodedStringWithOptions:0], @"size": @(data.length),
                      @"mimeType": type.preferredMIMEType ?: (id)NSNull.null}, nil);
    });
}
@end
#endif

SURFACE_APPLE_PLUGIN(files, ^(NSString *op, NSDictionary *args, SurfaceCompletion done) {
#if TARGET_OS_IOS
    NSString *mime = args[@"mimeType"];
    if (![op isEqualToString:@"pick"] || ![mime isKindOfClass:NSString.class]) {
        done(nil, @"Invalid document picker operation"); return;
    }
    NSDictionary *wildcards = @{@"*/*": UTTypeItem, @"image/*": UTTypeImage, @"audio/*": UTTypeAudio,
                                @"video/*": UTTypeMovie, @"text/*": UTTypeText};
    UTType *type = wildcards[mime] ?: [UTType typeWithMIMEType:mime];
    if (!type) { done(nil, @"Unsupported MIME type"); return; }
    UIViewController *presenter = surface_apple_presenter();
    if (!presenter || activePicker) { done(nil, @"Document picker is busy or unavailable"); return; }
    activePicker = [SurfaceDocumentPicker new];
    activePicker.completion = done;
    UIDocumentPickerViewController *picker = [[UIDocumentPickerViewController alloc] initForOpeningContentTypes:@[type] asCopy:YES];
    picker.delegate = activePicker;
    [presenter presentViewController:picker animated:YES completion:nil];
#else
    done(nil, @"Document picker is unavailable on tvOS");
#endif
})
