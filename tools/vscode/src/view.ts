import { randomBytes } from 'node:crypto';
import * as vscode from 'vscode';
import { Bridge, type Message } from './bridge.ts';
import { findJava } from './java.ts';

const EDITOR_LANGUAGES: Record<string, string> = { json: 'json', graphql: 'graphql', html: 'html', xml: 'xml', js: 'javascript', css: 'css' };
const ALLOW = 'Allow';
const BLOCK = 'Block';
const START_TIMEOUT_MS = 10_000;

export class InspectorView implements vscode.WebviewViewProvider, vscode.Disposable {
  static readonly id = 'peephole.inspector';
  private readonly extensionUri: vscode.Uri;
  private webview?: vscode.Webview;
  private bridge?: Bridge;
  private starts = 0;

  constructor(extensionUri: vscode.Uri) {
    this.extensionUri = extensionUri;
  }

  resolveWebviewView(view: vscode.WebviewView): void {
    const files = vscode.Uri.joinPath(this.extensionUri, 'dist', 'webview');
    this.webview = view.webview;
    view.webview.options = { enableScripts: true, localResourceRoots: [files] };
    view.webview.onDidReceiveMessage((message: Message) => this.receive(message));
    view.webview.html = page(view.webview, files);
    view.onDidDispose(() => {
      this.webview = undefined;
      this.stop();
    });
  }

  async restart(): Promise<void> {
    if (!this.webview) return;
    this.stop();
    const start = this.starts;
    this.post({ event: 'starting' });
    try {
      const settings = vscode.workspace.getConfiguration('peephole');
      const java = await findJava(this.extensionUri.fsPath, settings.get('javaHome', ''));
      if (start !== this.starts) return;
      const adb = settings.get('adbPath', '');
      const classpath = vscode.Uri.joinPath(this.extensionUri, 'bridge').fsPath;
      const args = ['-Xmx512m', '-Dfile.encoding=UTF-8', '-cp', `${classpath}/*`, 'np.com.manjultamrakar.peephole.bridge.MainKt'];
      this.bridge = new Bridge(java, adb ? [...args, '--adb', adb] : args, (event) => { if (start === this.starts) this.post(event); }, (reason) => this.fail(reason));
      this.post({ event: 'started' });
    } catch (error) {
      if (start === this.starts) this.fail(messageOf(error));
    }
  }

  async allowRealDevices(): Promise<void> {
    await vscode.commands.executeCommand(`${InspectorView.id}.focus`);
    try {
      for (let waited = 0; !this.bridge && waited < START_TIMEOUT_MS; waited += 100) await new Promise((resolve) => setTimeout(resolve, 100));
      const allowed = await this.ask('wifi', {});
      const choice = await vscode.window.showInformationMessage(
        `Real devices on this network are ${allowed ? 'allowed' : 'blocked'}.`,
        {
          modal: true,
          detail: 'Simulators can always connect. Every new device must be allowed first. Traffic is sent unencrypted, so use a network you trust. This also applies to the other Peephole tools.',
        },
        allowed ? BLOCK : ALLOW,
      );
      if (choice) await this.ask('wifi', { enabled: choice === ALLOW });
    } catch (error) {
      void vscode.window.showErrorMessage(messageOf(error));
    }
  }

  dispose(): void {
    this.stop();
  }

  private stop(): void {
    this.starts++;
    this.bridge?.stop();
    this.bridge = undefined;
  }

  private fail(reason: string): void {
    this.bridge = undefined;
    this.post({ event: 'failed', reason });
  }

  private post(message: Message): void {
    void this.webview?.postMessage(message);
  }

  private async receive({ id, method, params }: Message): Promise<void> {
    try {
      this.post({ id, result: await this.handle(method as string, (params ?? {}) as Message) });
    } catch (error) {
      this.post({ id, error: messageOf(error) });
    }
  }

  private async handle(method: string, params: Message): Promise<unknown> {
    switch (method) {
      case 'start': return this.restart();
      case 'settings': return vscode.commands.executeCommand('workbench.action.openSettings', 'peephole');
      case 'copyText': return vscode.env.clipboard.writeText(params.text as string);
      case 'copy':
      case 'copyMessages': return vscode.env.clipboard.writeText((await this.ask(method, params)) as string);
      case 'openText': return openText(params.text as string, params.language as string | null);
      case 'har': return saveHar((await this.ask(method, params)) as string);
      default: return this.ask(method, params);
    }
  }

  private async ask(method: string, params: Message): Promise<unknown> {
    if (!this.bridge) throw new Error('Peephole is not running');
    return this.bridge.request(method, params);
  }
}

async function openText(content: string, language: string | null): Promise<void> {
  const wanted = EDITOR_LANGUAGES[language ?? ''] ?? 'plaintext';
  const known = (await vscode.languages.getLanguages()).includes(wanted);
  const document = await vscode.workspace.openTextDocument({ content, language: known ? wanted : 'plaintext' });
  await vscode.window.showTextDocument(document, { preview: true });
}

async function saveHar(har: string): Promise<boolean> {
  const folder = vscode.workspace.workspaceFolders?.[0]?.uri;
  const target = await vscode.window.showSaveDialog({
    defaultUri: folder && vscode.Uri.joinPath(folder, 'network.har'),
    filters: { 'HTTP archive': ['har'] },
  });
  if (!target) return false;
  await vscode.workspace.fs.writeFile(target, Buffer.from(har));
  return true;
}

function messageOf(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}

function page(webview: vscode.Webview, files: vscode.Uri): string {
  const nonce = randomBytes(16).toString('hex');
  const file = (name: string) => webview.asWebviewUri(vscode.Uri.joinPath(files, name));
  return `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src ${webview.cspSource} 'unsafe-inline'; script-src 'nonce-${nonce}'">
<link rel="stylesheet" href="${file('style.css')}">
<title>Peephole</title>
</head>
<body><script nonce="${nonce}" src="${file('main.js')}"></script></body>
</html>`;
}
