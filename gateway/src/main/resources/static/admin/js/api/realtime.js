// Restricted STOMP 1.2 over the browser's native text WebSocket.
export function openRealtime({ path, token, destinations, ready, message, state = () => {} }) {
  const endpoint = new URL(path, location.origin);
  endpoint.protocol = endpoint.protocol === 'https:' ? 'wss:' : 'ws:';
  let socket, stopped = false, retry, interval, delay = 500;
  let sequence = 0;

  function connect() {
    const bearer = token();
    if (stopped || !bearer) return;
    const ws = new WebSocket(endpoint, 'v12.stomp');
    socket = ws;
    let pending = '', lastReceived = Date.now(), lastSent = lastReceived;
    let incoming = 0, outgoing = 0, subscribed = false, rejected = false;
    let deadline = Date.now() + 6000;
    const receipts = new Map();

    function frame(command, headers = {}, body = '') {
      const fields = Object.entries(headers).map(([key, value]) => `${key}:${value}`).join('\n');
      ws.send(`${command}\n${fields ? fields + '\n' : ''}\n${body}\0`);
      lastSent = Date.now();
    }
    function acknowledged(command, headers, body) {
      const receipt = `r${++sequence}`;
      return new Promise((resolve, reject) => {
        receipts.set(receipt, { resolve, reject, expires: Date.now() + 6000 });
        frame(command, { ...headers, receipt }, body);
      });
    }
    ws.onopen = () => frame('CONNECT', {
      'accept-version': '1.2', Authorization: `Bearer ${bearer}`, 'heart-beat': '10000,10000',
    });
    ws.onmessage = event => {
      if (socket !== ws || stopped) return;
      lastReceived = Date.now();
      pending += event.data;
      if (pending.length > 65536) { ws.close(4009); return; }
      try {
        for (let end; (end = pending.indexOf('\0')) >= 0;) {
          const raw = pending.slice(0, end).trimStart();
          pending = pending.slice(end + 1);
          const separator = raw.indexOf('\n\n');
          const [command, ...lines] = raw.slice(0, separator).split('\n');
          const headers = Object.fromEntries(lines.map(line => [line.slice(0, line.indexOf(':')), line.slice(line.indexOf(':') + 1)]));
          const body = raw.slice(separator + 2);
          if (command === 'CONNECTED') {
            const [serverSends, serverReceives] = (headers['heart-beat'] || '0,0').split(',').map(Number);
            incoming = serverSends ? Math.max(10000, serverSends) : 0;
            outgoing = serverReceives ? Math.max(10000, serverReceives) : 0;
            const subscriptions = destinations.map((destination, i) =>
              acknowledged('SUBSCRIBE', { id: `sub${i}`, destination, ack: 'auto' }));
            Promise.all(subscriptions).then(() => {
              if (socket !== ws || stopped || ws.readyState !== WebSocket.OPEN) return;
              subscribed = true;
              delay = 500;
              return ready?.((destination, data) =>
                acknowledged('SEND', { destination, 'content-type': 'application/json' }, JSON.stringify(data)));
            }).catch(() => ws.close());
          } else if (command === 'RECEIPT') {
            const receipt = receipts.get(headers['receipt-id']);
            receipts.delete(headers['receipt-id']);
            receipt?.resolve();
          } else if (command === 'MESSAGE') {
            message?.(headers.destination, JSON.parse(body));
          } else if (command === 'ERROR') {
            rejected = true;
            ws.close();
          }
        }
        pending = pending.replace(/^\n+/, '');
      } catch {
        ws.close();
      }
    };
    interval = setInterval(() => {
      const now = Date.now();
      if ((!subscribed && now >= deadline) ||
          [...receipts.values()].some(receipt => now >= receipt.expires) ||
          (incoming && now - lastReceived > incoming * 2)) {
        ws.close();
      } else if (ws.readyState === WebSocket.OPEN && outgoing && now - lastSent >= outgoing) {
        ws.send('\n');
        lastSent = now;
      }
    }, 500);
    ws.onclose = event => {
      clearInterval(interval);
      for (const receipt of receipts.values()) receipt.reject(new Error('Conexión cerrada'));
      receipts.clear();
      if (stopped || socket !== ws) return;
      const denied = rejected || event.code === 1008;
      state(denied ? 'denied' : 'disconnected');
      if (!denied && token()) {
        retry = setTimeout(connect, delay);
        delay = Math.min(delay * 2, 10000);
      }
    };
  }

  connect();
  return () => {
    stopped = true;
    clearTimeout(retry);
    clearInterval(interval);
    socket?.close();
  };
}

export function mergeSnapshot(snapshot, events, key) {
  const byId = new Map();
  for (const entry of [...snapshot, ...events]) {
    const id = key(entry);
    if (id != null && !byId.has(id)) byId.set(id, entry);
  }
  return [...byId.values()];
}

export function refreshLatest(load, apply) {
  let generation = 0;
  return async () => {
    const request = ++generation;
    const result = await load();
    if (request === generation) apply(result);
  };
}

// Start buffering before subscription and repeat the snapshot after each receipt/reconnect.
export function snapshotStream(key, render) {
  let generation = 0, buffer = [], buffering = true, current = [];
  return {
    begin() { buffering = true; return ++generation; },
    message(value) {
      if (buffering) buffer.push(value);
      else render(current = mergeSnapshot(current, [value], key));
    },
    snapshot(request, rows) {
      if (generation !== request) return;
      current = mergeSnapshot(rows, [...buffer, ...current], key);
      buffering = false;
      buffer = [];
      render(current);
    },
  };
}

// Reconnect from page zero and stop at the last known entry or the end of the collection.
export async function readUntilKnown(readPage, key, lastKnown) {
  const rows = [];
  for (let page = 0; ; page++) {
    const result = await readPage(page);
    rows.push(...result.content);
    if (lastKnown == null || result.content.some(row => key(row) === lastKnown)
        || result.content.length === 0 || page + 1 >= result.totalPages) return rows;
  }
}
