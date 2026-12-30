import 'dart:convert';
import 'dart:math';
import 'dart:typed_data';

import 'throttling.dart';

class Recorder {
  Recorder(this._send, {this.maxBodyBytes = 256 * 1024, this.maxFrameBytes = 64 * 1024, Set<String> ignoredHosts = const {}, String? runId})
      : _ignoredHosts = {for (final host in ignoredHosts) host.toLowerCase()},
        _runId = runId ?? 'd${Random().nextInt(1 << 31).toRadixString(36)}';

  final void Function(String line) _send;
  final int maxBodyBytes;
  final int maxFrameBytes;
  final Set<String> _ignoredHosts;
  final String _runId;
  int _ids = 0;
  bool enabled = true;
  final throttling = Throttling();

  bool wants(Uri url) => enabled && !_ignoredHosts.contains(url.host.toLowerCase());

  String nextId() => '$_runId-${++_ids}';

  void emit(String type, Map<String, Object?> event) {
    if (!enabled) return;
    _send(
        jsonEncode({'t': type, 'seq': 0, 'ts': DateTime.now().millisecondsSinceEpoch, ...event}..removeWhere((_, value) => value == null)));
  }
}

void safely(void Function() block) {
  try {
    block();
  } catch (_) {}
}

class Capture {
  Capture(this.max);

  final int max;
  final _bytes = BytesBuilder();
  int size = 0;

  void add(List<int> data) {
    size += data.length;
    final room = max - _bytes.length;
    if (room > 0) _bytes.add(data.length > room ? data.sublist(0, room) : data);
  }

  Uint8List get bytes => _bytes.toBytes();

  Map<String, Object?> toJson() => {'base64': base64Encode(bytes), 'size': size};
}
