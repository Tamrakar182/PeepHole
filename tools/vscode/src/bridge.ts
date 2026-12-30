import { spawn, type ChildProcess } from 'node:child_process';
import { createInterface } from 'node:readline';

export type Message = Record<string, unknown>;

type Waiting = { resolve: (value: unknown) => void; reject: (error: Error) => void };

export class Bridge {
  private readonly process: ChildProcess;
  private readonly waiting = new Map<number, Waiting>();
  private lastId = 0;
  private stopped = false;
  private errors = '';

  constructor(command: string, args: string[], onEvent: (event: Message) => void, onExit: (reason: string) => void) {
    this.process = spawn(command, args, { stdio: 'pipe', windowsHide: true });
    const ended = (reason: string) => {
      this.waiting.forEach(({ reject }) => reject(new Error(reason)));
      this.waiting.clear();
      if (!this.stopped) onExit(reason);
      this.stopped = true;
    };
    this.process.on('error', (error) => ended(error.message));
    this.process.on('close', (code) => ended(this.errors.trim() || `Peephole stopped with code ${code}`));
    this.process.stdin?.on('error', () => {});
    this.process.stderr?.on('data', (data) => { this.errors = (this.errors + data).slice(-2000); });
    createInterface({ input: this.process.stdout! }).on('line', (line) => {
      const message = JSON.parse(line) as Message;
      if (message.event) return onEvent(message);
      const request = this.waiting.get(message.id as number);
      this.waiting.delete(message.id as number);
      if ('error' in message) request?.reject(new Error(String(message.error)));
      else request?.resolve(message.result);
    });
  }

  request(method: string, params: Message = {}): Promise<unknown> {
    if (this.stopped) return Promise.reject(new Error('Peephole is not running'));
    const id = ++this.lastId;
    return new Promise((resolve, reject) => {
      this.waiting.set(id, { resolve, reject });
      this.process.stdin!.write(JSON.stringify({ id, method, params }) + '\n');
    });
  }

  stop(): void {
    this.stopped = true;
    this.process.stdin?.end();
    const timer = setTimeout(() => this.process.kill(), 5000);
    this.process.on('close', () => clearTimeout(timer));
  }
}
