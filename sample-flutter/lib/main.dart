import 'dart:convert';
import 'dart:io';

import 'package:dio/dio.dart' show Dio, FormData;
import 'package:http/http.dart' as http;
import 'package:material_ui/material_ui.dart';
import 'package:peephole_flutter/peephole_flutter.dart';
import 'package:sqflite/sqflite.dart';

void main() {
  Peephole.start();
  runApp(const MaterialApp(home: Sample()));
}

const _api = 'https://jsonplaceholder.typicode.com';
const _json = {'Content-Type': 'application/json'};

final _demos = <String, Future<String> Function()>{
  'http': () async {
    final response = await http.get(Uri.parse('$_api/posts/1'), headers: {'Authorization': 'Bearer sample-secret'});
    return (jsonDecode(response.body) as Map)['title'] as String;
  },
  'http post': () async {
    final response = await http.post(Uri.parse('$_api/posts'), headers: _json, body: jsonEncode({'title': 'from Flutter'}));
    return (jsonDecode(response.body) as Map)['title'] as String;
  },
  'dio': () async => ((await Dio().get<Map<String, dynamic>>('$_api/todos/1')).data!)['title'] as String,
  'dio form': () async {
    final response = await Dio().post<Object?>('https://httpbin.org/post', data: FormData.fromMap({'name': 'Peephole'}));
    return '${response.statusCode}';
  },
  'GraphQL': () async {
    final response = await http.post(
      Uri.parse('https://countries.trevorblades.com/graphql'),
      headers: _json,
      body: jsonEncode({
        'operationName': 'Country',
        'query': r'query Country($code: ID!) { country(code: $code) { name } }',
        'variables': {'code': 'NP'},
      }),
    );
    return (((jsonDecode(response.body) as Map)['data'] as Map)['country'] as Map)['name'] as String;
  },
  'Failure': () => http.get(Uri.parse('https://nope.invalid/')).then((_) => 'Not expected', onError: (_) => 'failed as expected'),
  'WebSocket': () async {
    final socket = await WebSocket.connect('wss://ws.postman-echo.com/raw');
    socket.add('{"hello":"Peephole"}');
    final answer = await socket.first;
    await socket.close(1000, 'done');
    return '$answer';
  },
  'Database': () async {
    final db = await openDatabase('notes.db', version: 1, onCreate: (db, _) => db.execute('CREATE TABLE notes (id INTEGER PRIMARY KEY, text TEXT)'));
    await db.insert('notes', {'text': 'Written at ${DateTime.now()}'});
    return '${Sqflite.firstIntValue(await db.rawQuery('SELECT count(*) FROM notes'))} notes';
  },
};

class Sample extends StatefulWidget {
  const Sample({super.key});

  @override
  State<Sample> createState() => _SampleState();
}

class _SampleState extends State<Sample> {
  final _results = <String, String>{};

  @override
  void initState() {
    super.initState();
    _demos.keys.forEach(_run);
  }

  Future<void> _run(String name) async {
    final result = await _demos[name]!().catchError((Object error) => 'Broken: $error');
    if (mounted) setState(() => _results[name] = result);
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: const Text('Peephole sample')),
    body: ListView(
      children: [
        for (final name in _demos.keys) ListTile(title: Text(name), subtitle: Text(_results[name] ?? '…'), onTap: () => _run(name)),
        ListTile(title: const Text('Image.network'), trailing: Image.network('https://httpbin.org/image/png', width: 48)),
      ],
    ),
  );
}
