import 'package:flutter/services.dart';
import 'package:image_picker/image_picker.dart';
import 'package:path/path.dart' as p;

enum PhotoSource { camera, gallery }

class PickedPhoto {
  const PickedPhoto({
    required this.fileName,
    required this.contentType,
    required this.bytes,
  });

  final String fileName;
  final String contentType;
  final Uint8List bytes;
}

class PhotoCaptureException implements Exception {
  const PhotoCaptureException(this.message);
  final String message;

  @override
  String toString() => message;
}

abstract class PhotoPicker {
  Future<PickedPhoto?> pickPhoto({PhotoSource source = PhotoSource.camera});
}

typedef ImagePickFn = Future<XFile?> Function({
  required ImageSource source,
  double? maxWidth,
  double? maxHeight,
  int? imageQuality,
});

/// Native camera/gallery photo picker backed by `image_picker`, with 1920px compression,
/// 10 MB limit, and MIME validation aligned with backend `QcValidation`.
class DevicePhotoPicker implements PhotoPicker {
  const DevicePhotoPicker({
    this.picker,
    this.pickImageOverride,
    this.clock,
  });

  static const int maxBytes = 10 * 1024 * 1024;
  static const double defaultMaxDimension = 1920;
  static const int defaultImageQuality = 82;
  static const Set<String> allowedContentTypes = {
    'image/jpeg',
    'image/png',
    'image/webp',
  };

  final ImagePicker? picker;
  final ImagePickFn? pickImageOverride;
  final DateTime Function()? clock;

  @override
  Future<PickedPhoto?> pickPhoto({PhotoSource source = PhotoSource.camera}) async {
    final imageSource = source == PhotoSource.camera ? ImageSource.camera : ImageSource.gallery;
    final XFile? file;
    try {
      final pickFn = pickImageOverride ?? (picker ?? ImagePicker()).pickImage;
      file = await pickFn(
        source: imageSource,
        maxWidth: defaultMaxDimension,
        maxHeight: defaultMaxDimension,
        imageQuality: defaultImageQuality,
      );
    } on PlatformException catch (e) {
      throw PhotoCaptureException(_mapPlatformError(e));
    }

    if (file == null) return null;

    final bytes = await file.readAsBytes();
    if (bytes.isEmpty) {
      throw const PhotoCaptureException('Captured photo is empty.');
    }
    if (bytes.length > maxBytes) {
      throw const PhotoCaptureException('Photo exceeds 10 MB limit.');
    }

    final contentType = resolveContentType(
      mimeType: file.mimeType,
      fileName: file.name,
      path: file.path,
      bytes: bytes,
      source: source,
    );
    if (!allowedContentTypes.contains(contentType)) {
      throw PhotoCaptureException(
        'Unsupported image type: $contentType (use JPEG, PNG, or WebP).',
      );
    }

    final rawName = file.name.trim().isNotEmpty ? file.name.trim() : file.path.trim();
    final baseName = rawName.isEmpty ? '' : p.basename(rawName);
    final fileName = baseName.isNotEmpty
        ? baseName
        : 'qc-photo-${(clock?.call() ?? DateTime.now().toUtc()).millisecondsSinceEpoch}.${_extForMime(contentType)}';

    return PickedPhoto(
      fileName: fileName,
      contentType: contentType,
      bytes: bytes,
    );
  }

  static String resolveContentType({
    String? mimeType,
    String? fileName,
    String? path,
    Uint8List? bytes,
    PhotoSource source = PhotoSource.camera,
  }) {
    if (mimeType != null && mimeType.trim().isNotEmpty) {
      var clean = mimeType.trim().toLowerCase().split(';').first.trim();
      if (clean == 'image/jpg') clean = 'image/jpeg';
      return clean;
    }
    final candidate = (fileName != null && fileName.trim().isNotEmpty ? fileName : path ?? '').trim();
    final ext = p.extension(candidate).toLowerCase();
    switch (ext) {
      case '.jpg' || '.jpeg':
        return 'image/jpeg';
      case '.png':
        return 'image/png';
      case '.webp':
        return 'image/webp';
      case '':
        final sniffed = sniffContentType(bytes);
        if (sniffed != null) return sniffed;
        return source == PhotoSource.camera ? 'image/jpeg' : 'application/octet-stream';
      default:
        return 'image/${ext.substring(1)}';
    }
  }

  static String? sniffContentType(Uint8List? bytes) {
    if (bytes == null) return null;
    if (bytes.length >= 3 && bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF) {
      return 'image/jpeg';
    }
    if (bytes.length >= 4 && bytes[0] == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47) {
      return 'image/png';
    }
    if (bytes.length >= 12 &&
        bytes[0] == 0x52 &&
        bytes[1] == 0x49 &&
        bytes[2] == 0x46 &&
        bytes[3] == 0x46 &&
        bytes[8] == 0x57 &&
        bytes[9] == 0x45 &&
        bytes[10] == 0x42 &&
        bytes[11] == 0x50) {
      return 'image/webp';
    }
    return null;
  }

  static String _extForMime(String mime) => switch (mime) {
        'image/png' => 'png',
        'image/webp' => 'webp',
        _ => 'jpg',
      };

  static String _mapPlatformError(PlatformException e) => switch (e.code) {
        'camera_access_denied' => 'Camera permission denied. Enable camera access in device settings.',
        'photo_access_denied' => 'Photo library permission denied. Enable photo access in device settings.',
        'no_available_camera' => 'No camera available on this device.',
        _ => e.message != null && e.message!.trim().isNotEmpty
            ? e.message!.trim()
            : 'Unable to capture photo (${e.code}).',
      };
}
