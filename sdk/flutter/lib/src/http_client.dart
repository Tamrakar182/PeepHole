import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'recorder.dart';
import 'web_socket.dart';

class PeepholeHttpOverrides extends HttpOverrides {
  PeepholeHttpOverrides(this._recorder, this._previous);

  final Recorder _recorder;
  final HttpOverrides? _previous;

  @override
  HttpClient createHttpClient(SecurityContext? context) =>
      RecordingHttpClient(_previous?.createHttpClient(context) ?? super.createHttpClient(context), _recorder);

  @override
  String findProxyFromEnvironment(Uri url, Map<String, String>? environment) =>
      _previous?.findProxyFromEnvironment(url, environment) ?? super.findProxyFromEnvironment(url, environment);
}

class RecordingHttpClient implements HttpClient {
  RecordingHttpClient(this._inner, this._recorder);

  final HttpClient _inner;
  final Recorder _recorder;

  Future<HttpClientRequest> _open(String method, Uri url, Future<HttpClientRequest> Function() open) async {
    if (!_recorder.wants(url)) return open();
    final call = HttpCall(_recorder, method, url);
    try {
      return _Request(await open(), call);
    } catch (error) {
      call
        ..request(const [], null)
        ..failure(error);
      rethrow;
    }
  }

  static Uri _url(String host, int port, String path) {
    final parts = Uri.tryParse(path);
    return Uri(scheme: 'http', host: host, port: port, path: parts?.path ?? path, query: (parts?.hasQuery ?? false) ? parts!.query : null);
  }

  @override
  Future<HttpClientRequest> openUrl(String method, Uri url) => _open(method, url, () => _inner.openUrl(method, url));
  @override
  Future<HttpClientRequest> open(String method, String host, int port, String path) =>
      _open(method, _url(host, port, path), () => _inner.open(method, host, port, path));
  @override
  Future<HttpClientRequest> getUrl(Uri url) => openUrl('GET', url);
  @override
  Future<HttpClientRequest> postUrl(Uri url) => openUrl('POST', url);
  @override
  Future<HttpClientRequest> putUrl(Uri url) => openUrl('PUT', url);
  @override
  Future<HttpClientRequest> deleteUrl(Uri url) => openUrl('DELETE', url);
  @override
  Future<HttpClientRequest> patchUrl(Uri url) => openUrl('PATCH', url);
  @override
  Future<HttpClientRequest> headUrl(Uri url) => openUrl('HEAD', url);
  @override
  Future<HttpClientRequest> get(String host, int port, String path) => open('GET', host, port, path);
  @override
  Future<HttpClientRequest> post(String host, int port, String path) => open('POST', host, port, path);
  @override
  Future<HttpClientRequest> put(String host, int port, String path) => open('PUT', host, port, path);
  @override
  Future<HttpClientRequest> delete(String host, int port, String path) => open('DELETE', host, port, path);
  @override
  Future<HttpClientRequest> patch(String host, int port, String path) => open('PATCH', host, port, path);
  @override
  Future<HttpClientRequest> head(String host, int port, String path) => open('HEAD', host, port, path);

  @override
  Duration get idleTimeout => _inner.idleTimeout;
  @override
  set idleTimeout(Duration value) => _inner.idleTimeout = value;
  @override
  Duration? get connectionTimeout => _inner.connectionTimeout;
  @override
  set connectionTimeout(Duration? value) => _inner.connectionTimeout = value;
  @override
  int? get maxConnectionsPerHost => _inner.maxConnectionsPerHost;
  @override
  set maxConnectionsPerHost(int? value) => _inner.maxConnectionsPerHost = value;
  @override
  bool get autoUncompress => _inner.autoUncompress;
  @override
  set autoUncompress(bool value) => _inner.autoUncompress = value;
  @override
  String? get userAgent => _inner.userAgent;
  @override
  set userAgent(String? value) => _inner.userAgent = value;
  @override
  set authenticate(Future<bool> Function(Uri url, String scheme, String? realm)? f) => _inner.authenticate = f;
  @override
  set authenticateProxy(Future<bool> Function(String host, int port, String scheme, String? realm)? f) => _inner.authenticateProxy = f;
  @override
  set badCertificateCallback(bool Function(X509Certificate cert, String host, int port)? callback) =>
      _inner.badCertificateCallback = callback;
  @override
  set connectionFactory(Future<ConnectionTask<Socket>> Function(Uri url, String? proxyHost, int? proxyPort)? f) =>
      _inner.connectionFactory = f;
  @override
  set findProxy(String Function(Uri url)? f) => _inner.findProxy = f;
  @override
  set keyLog(Function(String line)? callback) => _inner.keyLog = callback;
  @override
  void addCredentials(Uri url, String realm, HttpClientCredentials credentials) => _inner.addCredentials(url, realm, credentials);
  @override
  void addProxyCredentials(String host, int port, String realm, HttpClientCredentials credentials) =>
      _inner.addProxyCredentials(host, port, realm, credentials);
  @override
  void close({bool force = false}) => _inner.close(force: force);
}

List<List<String>> _headerList(HttpHeaders headers) {
  final out = <List<String>>[];
  headers.forEach((name, values) => out.addAll([
        for (final value in values) [name, value]
      ]));
  return out;
}

class HttpCall {
  HttpCall(this.recorder, this.method, this.url) : id = recorder.nextId();

  final Recorder recorder;
  final String method;
  final Uri url;
  final String id;
  final _watch = Stopwatch()..start();
  bool _requested = false;
  bool _done = false;

  void request(List<List<String>> headers, Capture? body) {
    if (_requested) return;
    _requested = true;
    safely(() => recorder.emit('http_request', {
          'id': id,
          'method': method.toUpperCase(),
          'url': '$url',
          'headers': headers,
          'client': 'DART',
          'body': body == null || body.size == 0 ? null : body.toJson(),
        }));
  }

  void response(HttpClientResponse response, Map<String, Object?>? body, {bool isFinal = true}) {
    if (_done) return;
    _done = isFinal;
    safely(() => recorder.emit('http_response', {
          'id': id,
          'code': response.statusCode,
          'message': response.reasonPhrase,
          'headers': _headerList(response.headers),
          'body': body,
          'durationMs': _watch.elapsedMilliseconds,
        }));
  }

  void failure(Object error) {
    if (_done) return;
    _done = true;
    safely(() => recorder.emit('http_failure', {'id': id, 'error': '$error', 'durationMs': _watch.elapsedMilliseconds}));
  }
}

class _Request implements HttpClientRequest {
  _Request(this._inner, this._call) : _body = Capture(_call.recorder.maxBodyBytes);

  final HttpClientRequest _inner;
  final HttpCall _call;
  final Capture _body;
  Future<HttpClientResponse>? _closed;
  bool _aborted = false;
  final _abort = Completer<void>();

  @override
  Future<HttpClientResponse> close() => _closed ??= _close();

  Future<HttpClientResponse> _close() async {
    if (_inner.headers.value(HttpHeaders.upgradeHeader)?.toLowerCase() == 'websocket') return _upgrade();
    _call.request(_headerList(_inner.headers), _body);
    try {
      await _waitToSend();
      return _Response(await _inner.close(), _call);
    } catch (error) {
      _call.failure(_aborted ? 'Cancelled' : error);
      rethrow;
    }
  }

  Future<void> _waitToSend() async {
    final throttling = _call.recorder.throttling;
    if (!throttling.active) return;
    await Future.any([Future<void>.delayed(throttling.requestDelay(_body.size)), _abort.future]);
    if (!throttling.offline || _aborted) return;
    const error = SocketException('Peephole simulates being offline');
    _inner.abort(error);
    unawaited(_inner.done.then((_) {}, onError: (_) {}));
    throw error;
  }

  Future<HttpClientResponse> _upgrade() async {
    _inner.headers.removeAll('sec-websocket-extensions');
    final log = WebSocketLog(_call.recorder, _call.id)..connect(_call.url, _headerList(_inner.headers));
    try {
      final response = await _inner.close();
      if (response.statusCode != HttpStatus.switchingProtocols) {
        log.failure('The server answered ${response.statusCode} ${response.reasonPhrase}', response.statusCode);
        return response;
      }
      log.open(_headerList(response.headers));
      return _UpgradedResponse(response, log);
    } catch (error) {
      log.failure('$error');
      rethrow;
    }
  }

  @override
  Future<HttpClientResponse> get done => _closed ?? _inner.done;

  @override
  void abort([Object? exception, StackTrace? stackTrace]) {
    _aborted = true;
    if (!_abort.isCompleted) _abort.complete();
    _call
      ..request(_headerList(_inner.headers), _body)
      ..failure('Cancelled');
    _inner.abort(exception, stackTrace);
  }

  @override
  void add(List<int> data) {
    _inner.add(data);
    _body.add(data);
  }

  @override
  Future<void> addStream(Stream<List<int>> stream) => _inner.addStream(stream.map((data) {
        _body.add(data);
        return data;
      }));

  void _text(String text) => safely(() => _body.add(_inner.encoding.encode(text)));

  @override
  void write(Object? object) {
    _inner.write(object);
    _text('$object');
  }

  @override
  void writeAll(Iterable<dynamic> objects, [String separator = '']) => write(objects.join(separator));
  @override
  void writeln([Object? object = '']) => write('$object\n');
  @override
  void writeCharCode(int charCode) => write(String.fromCharCode(charCode));

  @override
  void addError(Object error, [StackTrace? stackTrace]) => _inner.addError(error, stackTrace);
  @override
  Future<void> flush() => _inner.flush();
  @override
  Encoding get encoding => _inner.encoding;
  @override
  set encoding(Encoding value) => _inner.encoding = value;
  @override
  bool get bufferOutput => _inner.bufferOutput;
  @override
  set bufferOutput(bool value) => _inner.bufferOutput = value;
  @override
  int get contentLength => _inner.contentLength;
  @override
  set contentLength(int value) => _inner.contentLength = value;
  @override
  bool get followRedirects => _inner.followRedirects;
  @override
  set followRedirects(bool value) => _inner.followRedirects = value;
  @override
  int get maxRedirects => _inner.maxRedirects;
  @override
  set maxRedirects(int value) => _inner.maxRedirects = value;
  @override
  bool get persistentConnection => _inner.persistentConnection;
  @override
  set persistentConnection(bool value) => _inner.persistentConnection = value;
  @override
  HttpConnectionInfo? get connectionInfo => _inner.connectionInfo;
  @override
  List<Cookie> get cookies => _inner.cookies;
  @override
  HttpHeaders get headers => _inner.headers;
  @override
  String get method => _inner.method;
  @override
  Uri get uri => _inner.uri;
}

abstract class _ResponseBase extends Stream<List<int>> implements HttpClientResponse {
  _ResponseBase(this._inner);

  final HttpClientResponse _inner;

  @override
  X509Certificate? get certificate => _inner.certificate;
  @override
  HttpClientResponseCompressionState get compressionState => _inner.compressionState;
  @override
  HttpConnectionInfo? get connectionInfo => _inner.connectionInfo;
  @override
  int get contentLength => _inner.contentLength;
  @override
  List<Cookie> get cookies => _inner.cookies;
  @override
  HttpHeaders get headers => _inner.headers;
  @override
  bool get isRedirect => _inner.isRedirect;
  @override
  bool get persistentConnection => _inner.persistentConnection;
  @override
  String get reasonPhrase => _inner.reasonPhrase;
  @override
  List<RedirectInfo> get redirects => _inner.redirects;
  @override
  int get statusCode => _inner.statusCode;
  @override
  Future<Socket> detachSocket() => _inner.detachSocket();
  @override
  Future<HttpClientResponse> redirect([String? method, Uri? url, bool? followLoops]) => _inner.redirect(method, url, followLoops);
}

class _Response extends _ResponseBase {
  _Response(super._inner, this._call) : _body = Capture(_call.recorder.maxBodyBytes) {
    _unfinished = Timer(const Duration(milliseconds: 500), () {
      _call.response(_inner, {'omitted': 'The app has not read the whole body (yet)', 'size': _inner.contentLength}, isFinal: false);
    });
  }

  final HttpCall _call;
  final Capture _body;
  late final Timer _unfinished;

  Stream<List<int>> _arriving() {
    final throttling = _call.recorder.throttling;
    if (!throttling.active) return _inner;
    return _inner.asyncMap((data) async {
      await Future<void>.delayed(throttling.downloadDelay(data.length));
      return data;
    });
  }

  void _finish() {
    _unfinished.cancel();
    _call.response(_inner, _body.size == 0 ? null : _body.toJson());
  }

  @override
  StreamSubscription<List<int>> listen(void Function(List<int> event)? onData,
      {Function? onError, void Function()? onDone, bool? cancelOnError}) {
    late final StreamSubscription<List<int>> source;
    late final StreamController<List<int>> controller;
    controller = StreamController(
      sync: true,
      onListen: () => source = _arriving().listen(
        (data) {
          _body.add(data);
          controller.add(data);
        },
        onError: (Object error, StackTrace stackTrace) {
          _unfinished.cancel();
          _call.failure('Reading the body failed: $error');
          controller.addError(error, stackTrace);
        },
        onDone: () {
          _finish();
          controller.close();
        },
      ),
      onPause: () => source.pause(),
      onResume: () => source.resume(),
      onCancel: () {
        _finish();
        return source.cancel();
      },
    );
    return controller.stream.listen(onData, onError: onError, onDone: onDone, cancelOnError: cancelOnError);
  }

  @override
  Future<Socket> detachSocket() {
    _finish();
    return super.detachSocket();
  }

  @override
  Future<HttpClientResponse> redirect([String? method, Uri? url, bool? followLoops]) async {
    _unfinished.cancel();
    return _Response(await super.redirect(method, url, followLoops), _call);
  }
}

class _UpgradedResponse extends _ResponseBase {
  _UpgradedResponse(super._inner, this._log);

  final WebSocketLog _log;

  @override
  StreamSubscription<List<int>> listen(void Function(List<int> event)? onData,
          {Function? onError, void Function()? onDone, bool? cancelOnError}) =>
      _inner.listen(onData, onError: onError, onDone: onDone, cancelOnError: cancelOnError);

  @override
  Future<Socket> detachSocket() async => RecordingSocket(await _inner.detachSocket(), _log);
}
