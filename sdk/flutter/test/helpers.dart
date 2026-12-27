import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:peephole_flutter/src/http_client.dart';
import 'package:peephole_flutter/src/recorder.dart';

class Recording {
  Recording({int maxBodyBytes = 1000, Set<String> ignoredHosts = const {}}) {
    recorder = Recorder(lines.add, maxBodyBytes: maxBodyBytes, ignoredHosts: ignoredHosts, runId: 'd1');
  }

  final lines = <String>[];
  late final Recorder recorder;

  List<Map<String, dynamic>> get events => [for (final line in lines) jsonDecode(line) as Map<String, dynamic>];
  List<Map<String, dynamic>> of(String type) => [
        for (final e in events)
          if (e['t'] == type) e
      ];

  Future<T> run<T>(Future<T> Function() body, {HttpOverrides? previous}) =>
      HttpOverrides.runWithHttpOverrides(body, PeepholeHttpOverrides(recorder, previous));
}

Future<WebSocket> connect(String url, {Map<String, dynamic>? headers}) =>
    WebSocket.connect(url, headers: headers, customClient: HttpClient());

Future<void> until(bool Function() condition) async {
  for (var i = 0; !condition(); i++) {
    if (i > 500) throw TimeoutException('Never happened');
    await Future<void>.delayed(const Duration(milliseconds: 10));
  }
}

String text(Object? body) => utf8.decode(base64Decode((body as Map)['base64'] as String));

Future<HttpServer> startServer() async {
  final server = await HttpServer.bind('127.0.0.1', 0);
  server.listen((request) async {
    final response = request.response;
    switch (request.uri.path) {
      case '/ws':
        final socket = await WebSocketTransformer.upgrade(request, compression: CompressionOptions.compressionDefault);
        socket.listen((message) {
          socket.add(message);
          if (message is List) socket.close(1000, 'bye');
        });
        return;
      case '/slow':
        response
          ..bufferOutput = false
          ..write('one');
        await response.flush();
        await Future<void>.delayed(const Duration(milliseconds: 700));
        response.write('two');
      case '/gzip':
        response.headers
          ..contentType = ContentType.json
          ..set('content-encoding', 'gzip');
        response.add(gzip.encode(utf8.encode('{"zipped":true}')));
      case '/image':
        response.headers.contentType = ContentType('image', 'png');
        response.add([0x89, 0x50, 0, 255]);
      case '/moved':
        response
          ..statusCode = 302
          ..headers.set('location', '/a');
      case '/refused':
        response.statusCode = 403;
      default:
        await request.drain<void>();
        response.headers
          ..contentType = ContentType.json
          ..set('set-cookie', 'secret=1');
        response.write('{"a":"é"}');
    }
    await response.close().catchError((_) {});
  });
  return server;
}
