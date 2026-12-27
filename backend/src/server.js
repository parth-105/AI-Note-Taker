const http = require('http');
const app = require('./app');
const config = require('./config');
const { connectDb, disconnectDb } = require('./config/db');
const { initSockets, closeSockets } = require('./services/socketService');
const { resolveDoclingConfig } = require('./services/doclingService');
const { logInfo, extractHost } = require('./utils/logger');

const server = http.createServer(app);
initSockets(server);

let shuttingDown = false;

async function shutdown(signal) {
  if (shuttingDown) return;
  shuttingDown = true;
  console.log(`[server] received ${signal}, shutting down gracefully...`);
  try {
    await closeSockets();
    await new Promise((resolve) => server.close(() => resolve()));
    await disconnectDb();
    process.exit(0);
  } catch (err) {
    console.error('[server] error during shutdown', err);
    process.exit(1);
  }
}

process.on('SIGINT', () => shutdown('SIGINT'));
process.on('SIGTERM', () => shutdown('SIGTERM'));

async function start() {
  await connectDb(config.mongoUri);
  server.listen(config.port, async () => {
    const docling = await resolveDoclingConfig().catch(() => ({ url: '', source: 'none' }));
    logInfo('startup', {
      port: config.port,
      doclingEnabled: config.doclingEnabled,
      doclingHost: extractHost(docling.url),
      doclingSource: docling.source,
      aiEnabled: config.aiEnabled,
      llmProvider: config.llmProvider,
      geminiModel: config.geminiModel,
      geminiApiKeyConfigured: Boolean(config.geminiApiKey),
      cerebrasModel: config.cerebrasModel,
      cerebrasApiKeyConfigured: Boolean(config.cerebrasApiKey),
      groqModel: config.groqModel,
      groqApiKeyConfigured: Boolean(config.groqApiKey),
      embeddingsEnabled: config.embeddingsEnabled,
    });
  });
}

start().catch((err) => {
  console.error('[server] failed to start', err);
  process.exit(1);
});
