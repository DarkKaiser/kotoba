import { createAdminServer } from './app.mjs';

const PORT = Number(process.env.PORT || 4173);
const HOST = process.env.HOST || '127.0.0.1';

const { server, close } = createAdminServer();

server.listen(PORT, HOST, () => {
  console.log(`\n  Kotoba Master DB Admin 실행 중`);
  console.log(`  → http://${HOST}:${PORT}\n`);
});

let shuttingDown = false;
async function shutdown() {
  if (shuttingDown) return;
  shuttingDown = true;
  server.closeIdleConnections?.();
  await close();
  process.exit(0);
}

process.on('SIGINT', shutdown);
process.on('SIGTERM', shutdown);
