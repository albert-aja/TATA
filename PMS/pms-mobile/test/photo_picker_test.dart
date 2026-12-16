import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:image_picker/image_picker.dart';
import 'package:pms_mobile/core/media/photo_picker.dart';

void main() {
  test('camera capture forwards compression bounds and normalizes JPEG MIME/filename', () async {
    ImageSource? gotSource;
    double? gotMaxW;
    double? gotMaxH;
    int? gotQuality;

    final picker = DevicePhotoPicker(
      clock: () => DateTime.fromMillisecondsSinceEpoch(1734300000000, isUtc: true),
      pickImageOverride: ({required source, maxWidth, maxHeight, imageQuality}) async {
        gotSource = source;
        gotMaxW = maxWidth;
        gotMaxH = maxHeight;
        gotQuality = imageQuality;
        return XFile.fromData(
          Uint8List.fromList([0xFF, 0xD8, 0xFF]),
          mimeType: 'image/jpg; charset=utf-8',
        );
      },
    );

    final photo = await picker.pickPhoto(source: PhotoSource.camera);
    expect(gotSource, ImageSource.camera);
    expect(gotMaxW, DevicePhotoPicker.defaultMaxDimension);
    expect(gotMaxH, DevicePhotoPicker.defaultMaxDimension);
    expect(gotQuality, DevicePhotoPicker.defaultImageQuality);
    expect(photo, isNotNull);
    expect(photo!.contentType, 'image/jpeg');
    expect(photo.fileName, 'qc-photo-1734300000000.jpg');
    expect(photo.bytes, hasLength(3));
  });

  test('gallery infers PNG and WebP from filename and preserves explicit name', () async {
    final tmp = Directory.systemTemp.createTempSync('photo_picker_test_');
    addTearDown(() => tmp.deleteSync(recursive: true));

    final pngFile = File('${tmp.path}/scratch_mark.PNG')..writeAsBytesSync([1, 2, 3, 4]);
    final pngPicker = DevicePhotoPicker(
      pickImageOverride: ({required source, maxWidth, maxHeight, imageQuality}) async {
        expect(source, ImageSource.gallery);
        return XFile(pngFile.path);
      },
    );
    final png = await pngPicker.pickPhoto(source: PhotoSource.gallery);
    expect(png!.contentType, 'image/png');
    expect(png.fileName, 'scratch_mark.PNG');

    final webpFile = File('${tmp.path}/weld.webp')..writeAsBytesSync([5, 6, 7]);
    final webpPicker = DevicePhotoPicker(
      pickImageOverride: ({required source, maxWidth, maxHeight, imageQuality}) async =>
          XFile(webpFile.path),
    );
    final webp = await webpPicker.pickPhoto(source: PhotoSource.gallery);
    expect(webp!.contentType, 'image/webp');
    expect(webp.fileName, 'weld.webp');

    // Extensionless XFile.fromData still detects PNG from magic bytes
    final sniffPicker = DevicePhotoPicker(
      pickImageOverride: ({required source, maxWidth, maxHeight, imageQuality}) async =>
          XFile.fromData(Uint8List.fromList([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A])),
    );
    final sniffed = await sniffPicker.pickPhoto(source: PhotoSource.gallery);
    expect(sniffed!.contentType, 'image/png');
    expect(sniffed.fileName, endsWith('.png'));
  });

  test('returns null when user cancels capture', () async {
    final picker = DevicePhotoPicker(
      pickImageOverride: ({required source, maxWidth, maxHeight, imageQuality}) async => null,
    );
    expect(await picker.pickPhoto(), isNull);
  });

  test('rejects empty files, >10 MB files, and unsupported MIME types', () async {
    final emptyPicker = DevicePhotoPicker(
      pickImageOverride: ({required source, maxWidth, maxHeight, imageQuality}) async =>
          XFile.fromData(Uint8List(0), name: 'empty.jpg'),
    );
    expect(() => emptyPicker.pickPhoto(), throwsA(isA<PhotoCaptureException>()));

    final oversizedPicker = DevicePhotoPicker(
      pickImageOverride: ({required source, maxWidth, maxHeight, imageQuality}) async =>
          XFile.fromData(Uint8List(DevicePhotoPicker.maxBytes + 1), name: 'huge.jpg'),
    );
    expect(() => oversizedPicker.pickPhoto(), throwsA(isA<PhotoCaptureException>()));

    final gifPicker = DevicePhotoPicker(
      pickImageOverride: ({required source, maxWidth, maxHeight, imageQuality}) async =>
          XFile.fromData(Uint8List.fromList([1, 2]), name: 'anim.gif', mimeType: 'image/gif'),
    );
    expect(() => gifPicker.pickPhoto(), throwsA(isA<PhotoCaptureException>()));
  });

  test('maps PlatformException camera_access_denied to friendly PhotoCaptureException', () async {
    final picker = DevicePhotoPicker(
      pickImageOverride: ({required source, maxWidth, maxHeight, imageQuality}) async {
        throw PlatformException(code: 'camera_access_denied');
      },
    );
    await expectLater(
      () => picker.pickPhoto(),
      throwsA(
        isA<PhotoCaptureException>().having(
          (e) => e.message,
          'message',
          contains('Camera permission denied'),
        ),
      ),
    );
  });
}
