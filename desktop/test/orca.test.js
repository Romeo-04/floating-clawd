import { describe, it, expect } from 'vitest';
import { parseAgentList, finishedAgents, noticeFor } from '../src/core/orca.js';

const agent = (id, state, extra = {}) => ({ orcaSessionId: id, state, ...extra });
const states = obj => new Map(Object.entries(obj));

describe('parseAgentList', () => {
  it('returns the agents from the CLI envelope', () => {
    const out = JSON.stringify({ ok: true, result: { agents: [agent('a', 'working'), { kind: 'terminal' }] } });
    expect(parseAgentList(out)).toEqual([agent('a', 'working')]);
  });

  it('rejects an error envelope', () => {
    expect(() => parseAgentList(JSON.stringify({ ok: false, error: { message: 'not running' } }))).toThrow();
  });

  it('rejects text that is not JSON', () => {
    expect(() => parseAgentList('Orca is not running')).toThrow();
  });
});

describe('finishedAgents', () => {
  it('reports nothing on the first poll, only a baseline', () => {
    const { next, finished } = finishedAgents(null, [agent('a', 'done'), agent('b', 'working')]);
    expect(finished).toEqual([]);
    expect(next).toEqual(states({ a: 'done', b: 'working' }));
  });

  it('reports an agent that went from working to done', () => {
    const { finished } = finishedAgents(states({ a: 'working' }), [agent('a', 'done')]);
    expect(finished.map(a => a.orcaSessionId)).toEqual(['a']);
  });

  it('reports an agent that finished after waiting on the user', () => {
    const { finished } = finishedAgents(states({ a: 'blocked' }), [agent('a', 'done')]);
    expect(finished).toHaveLength(1);
  });

  it('does not repeat an agent that was already done', () => {
    const { finished } = finishedAgents(states({ a: 'done' }), [agent('a', 'done')]);
    expect(finished).toEqual([]);
  });

  it('ignores an agent that shows up already done', () => {
    const { finished } = finishedAgents(states({}), [agent('a', 'done')]);
    expect(finished).toEqual([]);
  });

  it('reports a new agent that started and finished between two polls', () => {
    const { finished } = finishedAgents(states({}), [agent('a', 'done', { updatedAt: 5000 })], 4000);
    expect(finished).toHaveLength(1);
  });

  it('ignores a new agent whose last update is older than the last poll', () => {
    const { finished } = finishedAgents(states({}), [agent('a', 'done', { updatedAt: 3000 })], 4000);
    expect(finished).toEqual([]);
  });

  it('ignores agents that are still working', () => {
    const { finished } = finishedAgents(states({ a: 'working' }), [agent('a', 'working')]);
    expect(finished).toEqual([]);
  });
});

describe('noticeFor', () => {
  it('uses the repo, title and a plain-text snippet', () => {
    const n = noticeFor(agent('a', 'done', {
      repo: 'portfolio', title: 'UI polish', lastAssistantMessage: '## Done\nI merged **PR #37**\n\ninto `main_v2`.',
    }));
    expect(n).toEqual({ id: 'a', where: 'portfolio', title: 'UI polish', snippet: 'Done I merged PR #37 into main_v2.' });
  });

  it('falls back to the workspace and generic text', () => {
    const n = noticeFor(agent('a', 'done', { workspace: 'KitaKo workspace', title: null, lastAssistantMessage: null }));
    expect(n).toMatchObject({ where: 'KitaKo workspace', title: 'Task finished', snippet: '' });
  });

  it('shortens a long snippet', () => {
    const n = noticeFor(agent('a', 'done', { lastAssistantMessage: 'x'.repeat(500) }));
    expect(n.snippet).toHaveLength(160);
    expect(n.snippet.endsWith('…')).toBe(true);
  });
});
