import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;

import 'helpers.dart';

void main() {
  test('writes the messages that peephole-core expects', () async {
    final server = await startServer();
    final base = 'http://127.0.0.1:${server.port}';
    final r = Recording();
    await r.run(() async {
      await http.post(Uri.parse('$base/graphql'),
          headers: {'content-type': 'application/json', 'authorization': 'Bearer x'}, body: '{"query":"query Me { me { id } }"}');
      await http.get(Uri.parse('$base/image'));
      await http.get(Uri.parse('http://127.0.0.1:1/')).then((_) {}, onError: (_) {});
      final socket = await connect('${base.replaceFirst('http', 'ws')}/ws');
      final done = socket.drain<void>();
      socket
        ..add('{"id":"1","type":"subscribe","payload":{"query":"subscription OnMsg { m }"}}')
        ..add([0, 255]);
      await done;
      await until(() => r.of('ws_closed').isNotEmpty);
    });
    final port = server.port;
    await server.close(force: true);

    final written = [
      for (final event in r.events)
        jsonEncode({
          ...event,
          'ts': 0,
          if (event.containsKey('durationMs')) 'durationMs': 5,
          if (event.containsKey('error')) 'error': 'Connection refused',
          if (event['headers'] case final List<dynamic> headers)
            'headers': [
              for (final h in headers.cast<List<dynamic>>())
                if (!const {'date', 'host', 'user-agent', 'sec-websocket-key', 'sec-websocket-accept'}.contains(h.first)) h,
            ],
        }).replaceAll('$port', '8080'),
    ];
    final file = File('../../protocol/samples/flutter.ndjson');
    if (Platform.environment.containsKey('UPDATE_SAMPLES')) file.writeAsStringSync('${written.join('\n')}\n');
    expect(written, file.readAsLinesSync());
  });
}
