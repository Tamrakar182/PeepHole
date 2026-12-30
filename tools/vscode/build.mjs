import { build } from 'esbuild';

const shared = { bundle: true, minify: true, logLevel: 'warning' };

await Promise.all([
  build({ ...shared, entryPoints: ['src/extension.ts'], outfile: 'dist/extension.js', platform: 'node', target: 'node20', format: 'cjs', external: ['vscode'] }),
  build({ ...shared, entryPoints: ['webview/main.ts', 'webview/style.css'], outdir: 'dist/webview', platform: 'browser', target: 'es2022' }),
]);
