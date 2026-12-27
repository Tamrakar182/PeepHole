import { useEffect, useState } from 'react';
import { Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import axios from 'axios';
import { fetch as expoFetch } from 'expo/fetch';

const API = 'https://jsonplaceholder.typicode.com';
const GRAPHQL = 'https://countries.trevorblades.com/graphql';
const json = { 'Content-Type': 'application/json' };

const DEMOS = {
  'fetch': async () => (await (await fetch(`${API}/posts/1`, { headers: { Authorization: 'Bearer sample-secret' } })).json()).title,
  'expo/fetch': async () => {
    const response = await expoFetch(`${API}/posts`, { method: 'POST', headers: json, body: JSON.stringify({ title: 'from Expo' }) });
    return (await response.json()).title;
  },
  'Streamed': async () => {
    const reader = (await expoFetch(`${API}/photos?_limit=40`)).body.getReader();
    let size = 0;
    for (let part = await reader.read(); !part.done; part = await reader.read()) size += part.value.length;
    return `${size} bytes`;
  },
  'axios': async () => (await axios.get(`${API}/todos/1`)).data.title,
  'GraphQL': async () => {
    const body = JSON.stringify({ operationName: 'Country', query: 'query Country($code: ID!) { country(code: $code) { name } }', variables: { code: 'NP' } });
    return (await (await fetch(GRAPHQL, { method: 'POST', headers: json, body })).json()).data.country.name;
  },
  'Image': async () => `${(await (await fetch('https://httpbin.org/image/png')).blob()).size} bytes`,
  'Form': async () => {
    const form = new FormData();
    form.append('name', 'Peephole');
    return (await axios.post('https://httpbin.org/post', form)).status;
  },
  'Failure': () => fetch('https://nope.invalid/').catch((error) => `failed as expected: ${error.message}`),
  'WebSocket': () => new Promise((resolve, reject) => {
    const socket = new WebSocket('wss://ws.postman-echo.com/raw');
    socket.onopen = () => socket.send('{"hello":"Peephole"}');
    socket.onmessage = ({ data }) => {
      resolve(data);
      socket.close(1000, 'done');
    };
    socket.onerror = () => reject(new Error('WebSocket failed'));
  }),
};

export default function App() {
  const [results, setResults] = useState({});
  const run = (name) => DEMOS[name]().then(
    (result) => setResults((all) => ({ ...all, [name]: String(result) })),
    (error) => setResults((all) => ({ ...all, [name]: `Broken: ${error.message}` })),
  );
  useEffect(() => {
    Object.keys(DEMOS).forEach(run);
  }, []);
  return (
    <ScrollView contentContainerStyle={styles.page}>
      <Text style={styles.title}>Peephole sample</Text>
      {Object.keys(DEMOS).map((name) => (
        <Pressable key={name} style={styles.row} onPress={() => run(name)}>
          <Text style={styles.name}>{name}</Text>
          <Text>{results[name] ?? '…'}</Text>
        </Pressable>
      ))}
      <View />
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  page: { padding: 24, paddingTop: 72, gap: 10, backgroundColor: '#fff' },
  title: { fontSize: 20, fontWeight: '600' },
  row: { padding: 10, borderRadius: 8, backgroundColor: '#f1f3f5' },
  name: { fontWeight: '600' },
});
