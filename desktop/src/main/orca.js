// Watches Orca's agents through its CLI (`orca agent list --json`) and emits 'finished'
// when one goes from working to done. If Orca isn't installed or running, it quietly
// retries every 30 s, so Clawd works the same without it.
import { execFile } from 'node:child_process';
import { existsSync } from 'node:fs';
import { join } from 'node:path';
import { EventEmitter } from 'node:events';
import { parseAgentList, finishedAgents } from '../core/orca.js';

const POLL_MS = 4000;
const RETRY_MS = 30_000;

// Orca sets ORCA_CLI_COMMAND in its own terminals; otherwise use the default install path, then PATH.
export function findOrcaCli(env = process.env) {
  const candidates = [
    env.ORCA_CLI_COMMAND,
    env.LOCALAPPDATA && join(env.LOCALAPPDATA, 'Programs', 'orca', 'resources', 'bin', 'orca.exe'),
  ];
  return candidates.find(p => p && existsSync(p)) ?? 'orca';
}

export class OrcaWatcher extends EventEmitter {
  #cli; #timer = null; #run = 0; #prev = null; #since = Infinity;

  constructor({ cli = findOrcaCli() } = {}) {
    super();
    this.#cli = cli;
  }

  get running() { return this.#timer !== null; }

  start() {
    if (this.running) return;
    this.#run++;
    this.#schedule(0, this.#run);
  }

  stop() {
    clearTimeout(this.#timer);
    this.#timer = null;
    this.#run++; // drops the answer of a poll that's still in flight
    this.#prev = null;
  }

  #schedule(delay, run) {
    this.#timer = setTimeout(() => this.#poll(run), delay);
  }

  #poll(run) {
    const opts = { timeout: 15_000, windowsHide: true, maxBuffer: 16 * 1024 * 1024 };
    const startedAt = Date.now();
    execFile(this.#cli, ['agent', 'list', '--json'], opts, (err, stdout) => {
      if (run !== this.#run) return;
      let delay = POLL_MS;
      try {
        if (err) throw err;
        const { next, finished } = finishedAgents(this.#prev, parseAgentList(stdout), this.#since);
        this.#prev = next;
        this.#since = startedAt;
        for (const agent of finished) this.emit('finished', agent);
      } catch {
        this.#prev = null; // Orca is off or restarting: start from a fresh baseline next time
        delay = RETRY_MS;
      }
      this.#schedule(delay, run);
    });
  }
}
