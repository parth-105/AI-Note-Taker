import { MongoMemoryServer } from 'mongodb-memory-server';
import mongoose from 'mongoose';

// Prevent developer .env API keys from causing live external calls during tests.
process.env.GEMINI_API_KEY = '';
process.env.CEREBRAS_API_KEY = '';
process.env.GROQ_API_KEY = '';
process.env.CLOUD_LLM_API_KEY = '';
process.env.AI_ENABLED = 'false';
process.env.CLOUDINARY_CLOUD_NAME = '';
process.env.CLOUDINARY_API_KEY = '';
process.env.CLOUDINARY_API_SECRET = '';
process.env.DOCLING_ENABLED = 'false';
process.env.DOCLING_API_URL = '';
process.env.DOCLING_API_KEY = '';

let mongo;

beforeAll(async () => {
  mongo = await MongoMemoryServer.create();
  const uri = mongo.getUri();
  await mongoose.connect(uri);
});

afterAll(async () => {
  await mongoose.disconnect();
  if (mongo) await mongo.stop();
});

afterEach(async () => {
  const { collections } = mongoose.connection;
  for (const key of Object.keys(collections)) {
    await collections[key].deleteMany({});
  }
});
