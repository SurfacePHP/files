#import <AppKit/AppKit.h>
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>
#define PLUGIN_ID "files"
#include "abi.h"
#include "requests.h"

static NSDictionary *read_file(NSURL *url) {
    @try {
        NSNumber *regular = nil;
        if (![url getResourceValue:&regular forKey:NSURLIsRegularFileKey error:NULL] || !regular.boolValue)
            return failure(@"Selected item is not a regular file.");
        NSFileHandle *handle = [NSFileHandle fileHandleForReadingFromURL:url error:NULL];
        if (!handle) return failure(@"Cannot read selected file.");
        NSMutableData *data = [NSMutableData data];
        const NSUInteger limit = 1024 * 1024;
        @try {
            while (data.length <= limit) {
                NSData *chunk = [handle readDataUpToLength:limit + 1 - data.length error:NULL];
                if (!chunk) return failure(@"Cannot read selected file.");
                if (!chunk.length) break;
                [data appendData:chunk];
            }
        } @finally {
            [handle closeFile];
        }
        if (data.length > limit) return failure(@"File exceeds 1 MiB.");
        UTType *type = nil;
        [url getResourceValue:&type forKey:NSURLContentTypeKey error:NULL];
        return success(@{@"base64": [data base64EncodedStringWithOptions:0],
            @"size": @(data.length), @"mimeType": type.preferredMIMEType ?: (id)NSNull.null});
    } @catch (NSException *exception) {
        return failure(@"Cannot read selected file.");
    }
}

static NSDictionary *dispatch(NSString *operation, NSDictionary *payload) {
    if (!NSThread.isMainThread) return failure(@"File picker requires the app main thread.");
    if ([operation isEqualToString:@"poll"]) return poll_request(payload);
    if (![operation isEqualToString:@"pick"]) return failure(@"Unknown files operation.");
    static NSOpenPanel *activePanel;
    if (activePanel) return failure(@"A document picker is already open.");
    NSString *mime = text(payload, @"mimeType");
    if (!mime || [mime rangeOfString:@"^[A-Za-z0-9*.+_-]+/[A-Za-z0-9*.+_-]+$" options:NSRegularExpressionSearch].location == NSNotFound)
        return failure(@"Invalid MIME type.");
    NSOpenPanel *panel = NSOpenPanel.openPanel;
    panel.canChooseFiles = YES;
    panel.canChooseDirectories = NO;
    panel.allowsMultipleSelection = NO;
    if (![mime isEqualToString:@"*/*"]) {
        NSDictionary *wildcards = @{@"image/*": UTTypeImage, @"audio/*": UTTypeAudio,
            @"video/*": UTTypeMovie, @"text/*": UTTypeText};
        UTType *type = wildcards[mime] ?: [UTType typeWithMIMEType:mime];
        if (!type || type.dynamic) return failure(@"Unsupported MIME type on macOS.");
        panel.allowedContentTypes = @[type];
    }
    NSString *token = begin_request();
    if (!token) return failure(@"Too many uncollected file requests.");
    activePanel = panel;
    @try {
        [panel beginWithCompletionHandler:^(NSModalResponse response) {
            NSURL *url = activePanel.URL;
            activePanel = nil;
            if (response != NSModalResponseOK) {
                finish_request(token, success(nil));
                return;
            }
            if (!url) {
                finish_request(token, failure(@"No file selected."));
                return;
            }
            dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
                @autoreleasepool {
                    finish_request(token, read_file(url));
                }
            });
        }];
    } @catch (NSException *exception) {
        activePanel = nil;
        finish_request(token, failure(@"Cannot open file picker."));
    }
    return success(@{@"request": token});
}
