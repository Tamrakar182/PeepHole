import 'dart:async';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;

import 'helpers.dart';

void main() {
  late HttpServer server;
  late Uri url;
  var hits = 0;
  setUp(() async {
    hits = 0;
    server = await HttpServer.bind('127.0.0.1', 0);
    server.listen((request) async {
      hits++;
      await request.drain<void>();
      request.response.write('x' * 5000);
      await request.response.close();
    });
    url = Uri.parse('http://127.0.0.1:${server.port}/a');
  });
  tearDown(() => server.close(force: true));

  test('waits before the request and for the body', () async {
    final r = Recording(maxBodyBytes: 10000);
    r.recorder.throttling.apply('{"latencyMs":150,"uploadKbps":80,"downloadKbps":160}');
    final watch = Stopwatch()..start();
    final response = await r.run(() => http.post(url, body: 'y' * 1000));
    expect(response.body, 'x' * 5000);
    expect(watch.elapsedMilliseconds, inInclusiveRange(485, 1500));
    expect(text(r.of('http_response').last['body']), 'x' * 5000);
  });

  test('offline calls fail without reaching the server', () async {
    final r = Recording();
    r.recorder.throttling.apply('{"offline":true}');
    await expectLater(r.run(() => http.get(url)), throwsA(isA<Exception>()));
    expect(hits, 0);
    expect(r.of('http_failure').single['error'], contains('offline'));
    r.recorder.throttling.apply('{}');
    expect((await r.run(() => http.get(url))).statusCode, 200);
  });

  test('aborting ends the wait', () async {
    final r = Recording();
    r.recorder.throttling.apply('{"latencyMs":5000}');
    final watch = Stopwatch()..start();
    await r.run(() async {
      final request = await HttpClient().getUrl(url);
      Timer(const Duration(milliseconds: 50), request.abort);
      await expectLater(request.close(), throwsA(isA<HttpException>()));
    });
    expect(watch.elapsedMilliseconds, lessThan(2000));
    expect(r.of('http_failure').single['error'], 'Cancelled');
  });
}
