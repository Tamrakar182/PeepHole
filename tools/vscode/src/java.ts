import { execFile } from 'node:child_process';
import { existsSync } from 'node:fs';
import { join } from 'node:path';
import { promisify } from 'node:util';

const MIN_VERSION = 21;
const executable = process.platform === 'win32' ? 'java.exe' : 'java';
const inHome = (home: string) => join(home, 'bin', executable);

export function majorVersion(output: string): number {
  return Number(/version "(\d+)/.exec(output)?.[1] ?? 0);
}

async function isUsable(java: string): Promise<boolean> {
  try {
    const { stderr, stdout } = await promisify(execFile)(java, ['-version'], { timeout: 10_000 });
    return majorVersion(stderr + stdout) >= MIN_VERSION;
  } catch {
    return false;
  }
}

export async function findJava(extensionPath: string, configuredHome: string): Promise<string> {
  if (configuredHome) {
    if (await isUsable(inHome(configuredHome))) return inHome(configuredHome);
    throw new Error(`peephole.javaHome isn't a Java ${MIN_VERSION} or newer installation: ${configuredHome}`);
  }
  const bundled = inHome(join(extensionPath, 'runtime'));
  if (existsSync(bundled)) return bundled;
  const installed = [process.env.JAVA_HOME && inHome(process.env.JAVA_HOME), executable].filter((path) => path) as string[];
  for (const java of installed) if (await isUsable(java)) return java;
  throw new Error(`Peephole needs Java ${MIN_VERSION} or newer on this computer. Install it, or set peephole.javaHome in the settings.`);
}
