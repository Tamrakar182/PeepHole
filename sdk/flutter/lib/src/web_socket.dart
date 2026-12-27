import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'recorder.dart';

class WebSocketLog {
  WebSocketLog(this._recorder, this._id);

  final Recorder _recorder;
  final String _id;
  bool _closing = false;
  int? _closeCode;
  String _closeReason = '';
  bool _ended = false;

  late final FrameReader sent = _reader('SENT');
  late final FrameReader received = _reader('RECEIVED');

  void connect(Uri url, List<List<String>> headers) {
    final shown = url.removeFragment().replace(scheme: url.isScheme('https') ? 'wss' : 'ws');
    safely(() => _recorder.emit('ws_connect', {'id': _id, 'url': '$shown', 'headers': headers, 'client': 'DART'}));
  }

  void open(List<List<String>> headers) => safely(() => _recorder.emit('ws_open', {'id': _id, 'code': 101, 'headers': headers}));

  FrameReader _reader(String direction) => FrameReader(
        maxBytes: _recorder.maxFrameBytes,
        onMessage: (isText, payload) => _recorder.emit('ws_frame', {
          'id': _id,
          'direction': direction,
          'frameType': isText ? 'TEXT' : 'BINARY',
          'payload': {...payload.toJson(), 'contentType': isText ? 'text/plain; charset=utf-8' : 'application/octet-stream'},
        }),
        onClose: (code, reason) {
          if (_closing) return ended();
          _closing = true;
          _closeCode = code;
          _closeReason = reason;
          _recorder.emit('ws_closing', {'id': _id, 'code': code, 'reason': reason, 'initiatedBy': direction});
        },
      );

  void failure(String error, [int? responseCode]) {
    if (_ended) return;
    _ended = true;
    safely(() => _recorder.emit('ws_failure', {'id': _id, 'error': error, 'responseCode': responseCode}));
  }

  void ended([Object? error]) {
    final code = _closeCode;
    if (code == null) return failure(error == null ? 'The connection ended without a close message' : '$error');
    if (_ended) return;
    _ended = true;
    safely(() => _recorder.emit('ws_closed', {'id': _id, 'code': code, 'reason': _closeReason}));
  }
}

class FrameReader {
  FrameReader({required this.maxBytes, required this.onMessage, required this.onClose});

  final int maxBytes;
  final void Function(bool isText, Capture payload) onMessage;
  final void Function(int code, String reason) onClose;

  final _header = <int>[];
  int _opcode = 0;
  bool _isLast = false;
  Uint8List? _mask;
  int _position = 0;
  int _remaining = -1;
  bool _messageIsText = false;
  Capture? _message;
  Capture? _control;

  void add(List<int> data) {
    var at = 0;
    while (at < data.length) {
      if (_remaining < 0) {
        _header.add(data[at++]);
        _readHeader();
      } else {
        final end = data.length - at < _remaining ? data.length : at + _remaining;
        _payload(data, at, end);
        _remaining -= end - at;
        at = end;
      }
      if (_remaining == 0) _endFrame();
    }
  }

  void _readHeader() {
    if (_header.length < 2) return;
    final short = _header[1] & 0x7f;
    final lengthBytes = short == 126
        ? 2
        : short == 127
            ? 8
            : 0;
    final isMasked = _header[1] & 0x80 != 0;
    if (_header.length < 2 + lengthBytes + (isMasked ? 4 : 0)) return;
    var length = lengthBytes == 0 ? short : 0;
    for (var i = 0; i < lengthBytes; i++) {
      length = length << 8 | _header[2 + i];
    }
    _isLast = _header[0] & 0x80 != 0;
    _opcode = _header[0] & 0x0f;
    _mask = isMasked ? Uint8List.fromList(_header.sublist(2 + lengthBytes)) : null;
    _position = 0;
    _remaining = length;
    _header.clear();
    if (_opcode >= 8) {
      _control = Capture(125);
    } else if (_opcode != 0) {
      _messageIsText = _opcode == 1;
      _message = Capture(maxBytes);
    }
  }

  void _payload(List<int> data, int start, int end) {
    final target = _opcode >= 8 ? _control : _message;
    final mask = _mask;
    if (target != null) {
      final part = Uint8List.fromList(data.sublist(start, end));
      if (mask != null) {
        for (var i = 0; i < part.length; i++) {
          part[i] ^= mask[(_position + i) & 3];
        }
      }
      target.add(part);
    }
    _position += end - start;
  }

  void _endFrame() {
    _remaining = -1;
    if (_opcode == 8) {
      final bytes = _control!.bytes;
      if (bytes.length < 2) return onClose(1005, '');
      onClose(bytes[0] << 8 | bytes[1], utf8.decode(bytes.sublist(2), allowMalformed: true));
    } else if (_opcode < 8 && _isLast) {
      final message = _message;
      _message = null;
      if (message != null) onMessage(_messageIsText, message);
    }
  }
}

class RecordingSocket extends Stream<Uint8List> implements Socket {
  RecordingSocket(this._inner, this._log) {
    unawaited(_inner.done.then((_) => _log.ended(), onError: _log.ended));
  }

  final Socket _inner;
  final WebSocketLog _log;

  @override
  StreamSubscription<Uint8List> listen(void Function(Uint8List event)? onData,
          {Function? onError, void Function()? onDone, bool? cancelOnError}) =>
      _inner
          .transform(StreamTransformer<Uint8List, Uint8List>.fromHandlers(
            handleData: (data, sink) {
              safely(() => _log.received.add(data));
              sink.add(data);
            },
            handleError: (error, stackTrace, sink) {
              _log.ended(error);
              sink.addError(error, stackTrace);
            },
            handleDone: (sink) {
              _log.ended();
              sink.close();
            },
          ))
          .listen(onData, onError: onError, onDone: onDone, cancelOnError: cancelOnError);

  void _sent(List<int> data) => safely(() => _log.sent.add(data));

  @override
  void add(List<int> data) {
    _sent(data);
    _inner.add(data);
  }

  @override
  Future<void> addStream(Stream<List<int>> stream) => _inner.addStream(stream.map((data) {
        _sent(data);
        return data;
      }));

  @override
  void write(Object? object) => add(_inner.encoding.encode('$object'));
  @override
  void writeAll(Iterable<dynamic> objects, [String separator = '']) => write(objects.join(separator));
  @override
  void writeln([Object? object = '']) => write('$object\n');
  @override
  void writeCharCode(int charCode) => write(String.fromCharCode(charCode));

  @override
  void destroy() {
    _log.ended();
    _inner.destroy();
  }

  @override
  void addError(Object error, [StackTrace? stackTrace]) => _inner.addError(error, stackTrace);
  @override
  Future<void> close() => _inner.close();
  @override
  Future<void> get done => _inner.done;
  @override
  Future<void> flush() => _inner.flush();
  @override
  Encoding get encoding => _inner.encoding;
  @override
  set encoding(Encoding value) => _inner.encoding = value;
  @override
  InternetAddress get address => _inner.address;
  @override
  int get port => _inner.port;
  @override
  InternetAddress get remoteAddress => _inner.remoteAddress;
  @override
  int get remotePort => _inner.remotePort;
  @override
  bool setOption(SocketOption option, bool enabled) => _inner.setOption(option, enabled);
  @override
  Uint8List getRawOption(RawSocketOption option) => _inner.getRawOption(option);
  @override
  void setRawOption(RawSocketOption option) => _inner.setRawOption(option);
}
