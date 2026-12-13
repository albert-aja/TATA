import 'dart:typed_data';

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

abstract class PhotoPicker {
  Future<PickedPhoto?> pickPhoto();
}

/// Default stub implementation used outside tests until a native camera plugin is wired.
class DevicePhotoPicker implements PhotoPicker {
  const DevicePhotoPicker();

  @override
  Future<PickedPhoto?> pickPhoto() async => null;
}
