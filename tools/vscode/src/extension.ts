import * as vscode from 'vscode';
import { InspectorView } from './view.ts';

export function activate(context: vscode.ExtensionContext): void {
  const view = new InspectorView(context.extensionUri);
  context.subscriptions.push(
    view,
    vscode.window.registerWebviewViewProvider(InspectorView.id, view, { webviewOptions: { retainContextWhenHidden: true } }),
    vscode.commands.registerCommand('peephole.open', () => vscode.commands.executeCommand(`${InspectorView.id}.focus`)),
    vscode.commands.registerCommand('peephole.restart', () => view.restart()),
    vscode.commands.registerCommand('peephole.allowRealDevices', () => view.allowRealDevices()),
    vscode.workspace.onDidChangeConfiguration((change) => {
      if (change.affectsConfiguration('peephole')) void view.restart();
    }),
  );
}
