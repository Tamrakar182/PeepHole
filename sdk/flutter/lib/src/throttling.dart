import 'dart:convert';

class Throttling {
  int _latencyMs = 0;
  bool offline = false;
  bool active = false;
  _Lane _upload = _Lane(0);
  _Lane _download = _Lane(0);

  void apply(String line) {
    final values = jsonDecode(line) as Map<String, dynamic>;
    int number(String key) => (values[key] as num?)?.toInt() ?? 0;
    _latencyMs = number('latencyMs');
    offline = values['offline'] == true;
    active = offline || _latencyMs > 0 || number('downloadKbps') > 0 || number('uploadKbps') > 0;
    _upload = _Lane(number('uploadKbps'));
    _download = _Lane(number('downloadKbps'));
  }

  Duration requestDelay(int bytes) => Duration(milliseconds: _latencyMs) + _upload.reserve(bytes);

  Duration downloadDelay(int bytes) => _download.reserve(bytes);
}

class _Lane {
  _Lane(this._kbps);

  final int _kbps;
  final _clock = Stopwatch()..start();
  Duration _freeAt = Duration.zero;

  Duration reserve(int bytes) {
    if (_kbps <= 0 || bytes <= 0) return Duration.zero;
    final now = _clock.elapsed;
    _freeAt = (_freeAt > now ? _freeAt : now) + Duration(microseconds: bytes * 8000 ~/ _kbps);
    return _freeAt - now;
  }
}
