/// Shows a Flutter app's traffic and databases in the Peephole tools.
library;

import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';

import 'src/http_client.dart';
import 'src/recorder.dart';

abstract final class Peephole {
  static const _control = MethodChannel('peephole_flutter');
  static const _events = BasicMessageChannel('peephole_flutter/events', StringCodec());
  static Recorder? _recorder;
  static HttpOverrides? _previous;

  static List<String>? _waiting;

  /// Records `dart:io` traffic in debug builds; call it first in `main`, after
  /// setting `HttpOverrides.global`. Only real iPhones need [host], your
  /// computer's address.
  static void start({
    String? host,
    int maxBodyBytes = 256 * 1024,
    Set<String>? redactHeaders,
    Set<String> ignoredHosts = const {},
  }) {
    if (!kDebugMode || _recorder != null || !(Platform.isAndroid || Platform.isIOS)) return;
    WidgetsFlutterBinding.ensureInitialized();
    final recorder = _recorder = Recorder(_send, maxBodyBytes: maxBodyBytes, ignoredHosts: ignoredHosts);
    _previous = HttpOverrides.current;
    HttpOverrides.global = PeepholeHttpOverrides(recorder, _previous);
    _control.setMethodCallHandler((call) async {
      if (call.method == 'throttle') recorder.throttling.apply(call.arguments as String);
    });
    final options = {
      'host': host,
      'options': jsonEncode({'maxBodyBytes': maxBodyBytes, if (redactHeaders != null) 'redactHeaders': redactHeaders.toList()}),
    };
    _waiting = [];
    unawaited(_control.invokeMethod<void>('start', options).then(
      (_) {
        final lines = _waiting;
        _waiting = null;
        lines?.forEach(_send);
      },
      onError: (Object error) {
        debugPrint('Peephole could not start: $error');
        _waiting = null;
        stop();
      },
    ));
  }

  /// Stops recording. Existing clients keep working.
  static void stop() {
    final recorder = _recorder;
    if (recorder == null) return;
    recorder.enabled = false;
    _recorder = null;
    _control.setMethodCallHandler(null);
    if (HttpOverrides.current is PeepholeHttpOverrides) HttpOverrides.global = _previous;
  }

  static void _send(String line) {
    final waiting = _waiting;
    if (waiting != null) return waiting.add(line);
    unawaited(_events.send(line).then((_) {}, onError: (Object _) {}));
  }
}
