export type Message = Record<string, any>;

declare function acquireVsCodeApi(): { postMessage(message: unknown): void };

const host = acquireVsCodeApi();
const waiting = new Map<number, { resolve: (value: any) => void; reject: (error: Error) => void }>();
let lastId = 0;

export function ask(method: string, params: Message = {}): Promise<any> {
  const id = ++lastId;
  return new Promise((resolve, reject) => {
    waiting.set(id, { resolve, reject });
    host.postMessage({ id, method, params });
  });
}

export function listen(onEvent: (event: Message) => void): void {
  window.addEventListener('message', ({ data }) => {
    if (data.event) return onEvent(data);
    const request = waiting.get(data.id);
    waiting.delete(data.id);
    if ('error' in data) request?.reject(new Error(data.error));
    else request?.resolve(data.result);
  });
}

let hideToast = 0;

export function toast(text: string): void {
  document.querySelector('.toast')?.remove();
  const element = Object.assign(document.createElement('div'), { className: 'toast', textContent: text });
  element.setAttribute('role', 'status');
  document.body.append(element);
  clearTimeout(hideToast);
  hideToast = window.setTimeout(() => element.remove(), 4000);
}

export function run(work: Promise<unknown>, done = ''): void {
  work.then(() => { if (done) toast(done); }, (error: Error) => toast(error.message));
}
