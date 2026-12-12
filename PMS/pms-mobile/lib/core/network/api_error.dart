import 'package:dio/dio.dart';

/// What went wrong talking to pms-backend. Decides retry vs reject in the queue.
sealed class ApiError implements Exception {
  const ApiError(this.message);
  final String message;

  /// Retry later: no connection, timeout, 408, 429, 5xx.
  bool get retryable => this is NetworkError || this is ServerError;

  factory ApiError.from(Object error) {
    if (error is ApiError) return error;
    if (error is! DioException) return ServerError(error.toString());
    final status = error.response?.statusCode;
    if (status == null) return const NetworkError('No connection');
    final msg = _message(error) ?? 'Request failed ($status)';
    final code = _code(error);
    if (status == 401) return UnauthorizedError(msg);
    if (status == 408 || status == 429 || status >= 500) return ServerError(msg);
    return BusinessError(status, msg, code: code);
  }

  static String? _message(DioException e) {
    final data = e.response?.data;
    if (data is Map && data['message'] is String) return data['message'] as String;
    return null;
  }

  static String? _code(DioException e) {
    final data = e.response?.data;
    if (data is Map && data['code'] is String) return data['code'] as String;
    return null;
  }

  @override
  String toString() => message;
}

class NetworkError extends ApiError {
  const NetworkError(super.message);
}

class UnauthorizedError extends ApiError {
  const UnauthorizedError(super.message);
}

class BusinessError extends ApiError {
  const BusinessError(this.status, super.message, {this.code});
  final int status;
  final String? code;
}

class ServerError extends ApiError {
  const ServerError(super.message);
}
