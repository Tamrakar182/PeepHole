import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:dio/dio.dart' show Dio, FormData;
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:peephole_flutter/src/web_socket.dart';

import 'helpers.dart';

void main() {
  late HttpServer server;
  late String base;
  setUp(() async {
    server = await startServer();
    base = 'http://127.0.0.1:${server.port}';
  });
  tearDown(() => server.close(force: true));

  test('records package:http', () async {
    final r = Recording();
    final response = await r.run(() => http.post(Uri.parse('$base/a?x=1'), headers: {'authorization': 'b'}, body: '{"é":1}'));
    expect(response.body, '{"a":"é"}');
    final request = r.of('http_request').single;
    expect(request['method'], 'POST');
    expect(request['url'], '$base/a?x=1');
    expect(text(request['body']), '{"é":1}');
    expect(request['headers'], contains(equals(['authorization', 'b'])));
    final answer = r.of('http_response').single;
    expect(answer['code'], 200);
    expect(answer['id'], request['id']);
    expect(text(answer['body']), '{"a":"é"}');
  });

  test('records dio, form data included', () async {
    final r = Recording();
    final data =
        await r.run(() async => (await Dio().post<Map<String, dynamic>>('$base/a', data: FormData.fromMap({'name': 'Peephole'}))).data);
    expect(data, {'a': 'é'});
    expect(text(r.of('http_request').single['body']), contains('Peephole'));
  });

  test('records the text that the app writes itself', () async {
    final r = Recording();
    await r.run(() async {
      final request = await (HttpClient()).post('127.0.0.1', server.port, '/a?b=c')
        ..write('a')
        ..writeln('b')
        ..writeAll([1, 2], ',')
        ..writeCharCode(33);
      await (await request.close()).drain<void>();
    });
    expect(text(r.of('http_request').single['body']), 'ab\n1,2!');
    expect(r.of('http_request').single['url'], '$base/a?b=c');
  });

  test('bodies are unzipped, and long ones cut', () async {
    final r = Recording(maxBodyBytes: 5);
    expect((await r.run(() => http.get(Uri.parse('$base/gzip')))).body, '{"zipped":true}');
    expect(text(r.of('http_response').single['body']), '{"zip');
    expect((r.of('http_response').single['body'] as Map)['size'], 15);
  });

  test('a slow body is reported twice: at first without', () async {
    final r = Recording();
    final parts = await r.run(() async => (await (await HttpClient().getUrl(Uri.parse('$base/slow'))).close()).map(utf8.decode).toList());
    expect(parts, ['one', 'two']);
    final [first, last] = r.of('http_response');
    expect((first['body'] as Map)['omitted'], isNotNull);
    expect(text(last['body']), 'onetwo');
  });

  test('a body that is cancelled is reported as far as it was read', () async {
    final r = Recording();
    final first = await r.run(() async => (await (await HttpClient().getUrl(Uri.parse('$base/slow'))).close()).first);
    expect(utf8.decode(first), 'one');
    expect(text(r.of('http_response').single['body']), 'one');
  });

  test('pausing reaches the connection', () async {
    final r = Recording();
    await r.run(() async {
      final response = await (await HttpClient().getUrl(Uri.parse('$base/a'))).close();
      final done = Completer<void>();
      final got = <int>[];
      final subscription = response.listen(got.addAll, onDone: done.complete)..pause();
      await Future<void>.delayed(const Duration(milliseconds: 50));
      expect(got, isEmpty);
      subscription.resume();
      await done.future;
      expect(utf8.decode(got), '{"a":"é"}');
    });
  });

  test('failures and cancelled calls reach the app unchanged', () async {
    final r = Recording();
    await r.run(() async {
      await expectLater(HttpClient().getUrl(Uri.parse('http://127.0.0.1:1/')), throwsA(isA<SocketException>()));
      final request = await HttpClient().getUrl(Uri.parse('$base/slow'));
      request.abort();
      await expectLater(request.close(), throwsA(isA<HttpException>()));
    });
    expect(r.of('http_request').length, 2);
    expect(r.of('http_failure').map((e) => e['error']), [contains('SocketException'), 'Cancelled']);
  });

  test('leaves ignored hosts alone and keeps the overrides of the app', () async {
    final r = Recording(ignoredHosts: {'127.0.0.1'});
    final own = _Own();
    await r.run(() => http.get(Uri.parse('$base/a')), previous: own);
    expect(r.lines, isEmpty);
    expect(own.created, 1);
  });

  test('records WebSocket messages, also when both sides offer compression', () async {
    final r = Recording();
    final big = 'x' * 70000;
    await r.run(() async {
      final socket = await connect('${base.replaceFirst('http', 'ws')}/ws', headers: {'x-a': 'b'});
      final got = <Object?>[];
      final done = socket.listen(got.add).asFuture<void>();
      socket
        ..add('hello é')
        ..add(big)
        ..add([1, 2, 3]);
      await done;
      expect(got, [
        'hello é',
        big,
        [1, 2, 3]
      ]);
      expect(socket.closeCode, 1000);
    });
    expect(r.of('ws_connect').single['url'], '${base.replaceFirst('http', 'ws')}/ws');
    expect(r.of('ws_connect').single['headers'], contains(equals(['x-a', 'b'])));
    expect(r.of('http_request'), isEmpty);
    final frames = r.of('ws_frame');
    expect(frames.where((f) => f['direction'] == 'SENT').map((f) => (f['payload'] as Map)['size']), [8, 70000, 3]);
    expect(frames.where((f) => f['direction'] == 'RECEIVED').map((f) => f['frameType']), ['TEXT', 'TEXT', 'BINARY']);
    expect(text(frames.first['payload']), 'hello é');
    await until(() => r.of('ws_closed').isNotEmpty);
    expect(r.of('ws_closing').single, containsPair('initiatedBy', 'RECEIVED'));
    expect(r.of('ws_closed').single, allOf(containsPair('code', 1000), containsPair('reason', 'bye')));
  });

  test('a WebSocket that is no longer listened to is closed too', () async {
    final r = Recording();
    await r.run(() async {
      final socket = await connect('${base.replaceFirst('http', 'ws')}/ws');
      socket.add('hi');
      expect(await socket.first, 'hi');
      await socket.close(1000, 'done');
    });
    await until(() => r.of('ws_closed').isNotEmpty);
    expect(r.of('ws_closing').single, allOf(containsPair('initiatedBy', 'SENT'), containsPair('reason', 'done')));
    expect(r.of('ws_closed').single['code'], 1000);
  });

  test('records WebSockets that are refused or dropped', () async {
    final r = Recording();
    await r.run(() => expectLater(connect('${base.replaceFirst('http', 'ws')}/refused'), throwsA(isA<WebSocketException>())));
    WebSocketLog(r.recorder, 'x').ended();
    final [refused, dropped] = r.of('ws_failure');
    expect(refused['responseCode'], 403);
    expect(dropped['error'], contains('without a close message'));
  });

  test('reads frames however they are split', () {
    final messages = <String>[];
    final closes = <int>[];
    final reader = FrameReader(
      maxBytes: 100,
      onMessage: (isText, payload) => messages.add('$isText ${utf8.decode(payload.bytes)}'),
      onClose: (code, _) => closes.add(code),
    );
    final bytes = [
      0x01, 0x02, 0x48, 0x65,
      0x89, 0x01, 0x21,
      0x80, 0x83, 1, 2, 3, 4, 0x6c ^ 1, 0x6c ^ 2, 0x6f ^ 3,
      0x81, 0x00,
      0x88, 0x00,
    ];
    reader.add(bytes);
    for (final byte in bytes) {
      reader.add([byte]);
    }
    expect(messages, ['true Hello', 'true ', 'true Hello', 'true ']);
    expect(closes, [1005, 1005]);
  });
}

class _Own extends HttpOverrides {
  int created = 0;

  @override
  HttpClient createHttpClient(SecurityContext? context) {
    created++;
    return super.createHttpClient(context);
  }
}
