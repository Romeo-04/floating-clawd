// Orca integration, pure parts: read `orca agent list --json` and spot agents that just finished.

export function parseAgentList(stdout) {
  const data = JSON.parse(stdout);
  const agents = data?.result?.agents;
  if (!data?.ok || !Array.isArray(agents)) throw new Error('Unexpected `orca agent list` output');
  return agents.filter(a => a && typeof a.orcaSessionId === 'string');
}

// `prev` maps session id → state from the last poll, or is null on the first poll, which only
// records a baseline (agents that were already done before Clawd started aren't news).
// An agent counts as finished when we saw it not-done and now see it done, or when it's new
// since the last poll (started at `since` ms) and already done: a quick task can start and
// finish between two polls.
export function finishedAgents(prev, agents, since = Infinity) {
  const next = new Map(agents.map(a => [a.orcaSessionId, a.state]));
  const justFinished = a => (prev.has(a.orcaSessionId)
    ? prev.get(a.orcaSessionId) !== 'done'
    : Number(a.updatedAt) >= since);
  const finished = prev ? agents.filter(a => a.state === 'done' && justFinished(a)) : [];
  return { next, finished };
}

const plain = text => String(text ?? '')
  .replace(/^\s*(#+|>)\s+/gm, '') // markdown headings and quotes
  .replace(/\*\*|__|`/g, '') // bold and code marks
  .replace(/\s+/g, ' ')
  .trim();

// What Clawd's speech bubble says about a finished agent.
export function noticeFor(agent) {
  const snippet = plain(agent.lastAssistantMessage);
  return {
    id: agent.orcaSessionId,
    where: plain(agent.repo || agent.workspace) || 'Orca',
    title: plain(agent.title) || 'Task finished',
    snippet: snippet.length > 160 ? `${snippet.slice(0, 159)}…` : snippet,
  };
}
