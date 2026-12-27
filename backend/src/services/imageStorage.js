const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const config = require('../config');

const UPLOAD_ROOT = path.resolve(__dirname, '../../uploads');
const IMAGE_DIR = path.join(UPLOAD_ROOT, 'images');
const MATERIAL_DIR = path.join(UPLOAD_ROOT, 'materials');

fs.mkdirSync(IMAGE_DIR, { recursive: true });
fs.mkdirSync(MATERIAL_DIR, { recursive: true });

function sanitizeFilename(originalName = 'file') {
  const base = path.basename(String(originalName || 'file'));
  const ext = path.extname(base).toLowerCase().replace(/[^a-z0-9.]/g, '');
  const stem = path
    .basename(base, path.extname(base))
    .replace(/[^a-zA-Z0-9_-]/g, '_')
    .replace(/_+/g, '_')
    .replace(/^_+|_+$/g, '')
    .slice(0, 48) || 'file';
  return `${Date.now()}-${crypto.randomUUID()}-${stem}${ext}`;
}

async function moveFile(srcPath, destPath) {
  try {
    await fs.promises.rename(srcPath, destPath);
  } catch (err) {
    if (err.code !== 'EXDEV') throw err;
    await fs.promises.copyFile(srcPath, destPath);
    await fs.promises.unlink(srcPath);
  }
}

async function safeUnlink(filePath) {
  if (!filePath) return;
  try {
    await fs.promises.unlink(filePath);
  } catch (err) {
    if (err.code !== 'ENOENT') {
      console.warn('[storage] failed to delete temp file:', filePath, err.message);
    }
  }
}

function isCloudinaryConfigured() {
  const { cloudName, apiKey, apiSecret } = config.cloudinary;
  return Boolean(cloudName && apiKey && apiSecret);
}

async function uploadToCloudinary(file, resourceType, folder) {
  const { cloudName, apiKey, apiSecret } = config.cloudinary;
  const timestamp = Math.floor(Date.now() / 1000);
  const sanitized = sanitizeFilename(file.originalname);
  const publicId = resourceType === 'raw' ? sanitized : sanitized.replace(/\.[^.]+$/, '');
  const signatureBase = `folder=${folder}&public_id=${publicId}&timestamp=${timestamp}${apiSecret}`;
  const signature = crypto.createHash('sha1').update(signatureBase).digest('hex');

  const buffer = file.buffer || await fs.promises.readFile(file.path);
  const form = new FormData();
  form.append('file', new Blob([buffer], { type: file.mimetype || 'application/octet-stream' }), path.basename(file.originalname || 'file'));
  form.append('api_key', apiKey);
  form.append('timestamp', String(timestamp));
  form.append('folder', folder);
  form.append('public_id', publicId);
  form.append('signature', signature);

  const response = await fetch(
    `https://api.cloudinary.com/v1_1/${encodeURIComponent(cloudName)}/${resourceType}/upload`,
    { method: 'POST', body: form }
  );
  const payload = await response.json().catch(() => null);
  if (!response.ok || !payload?.secure_url) {
    throw new Error(payload?.error?.message || `Cloudinary upload failed (${response.status})`);
  }

  if (file.path) await safeUnlink(file.path);
  return {
    storage: 'cloudinary',
    url: payload.secure_url,
    filename: payload.public_id,
    sizeBytes: file.size || buffer.length,
    mime: file.mimetype,
    width: payload.width,
    height: payload.height,
  };
}

async function storeLocally(file, targetDir, publicPrefix) {
  const filename = sanitizeFilename(file.originalname);
  const dest = path.join(targetDir, filename);
  if (file.path) {
    await moveFile(file.path, dest);
  } else if (file.buffer) {
    await fs.promises.writeFile(dest, file.buffer);
  } else {
    throw new Error('Uploaded file is missing both path and buffer');
  }

  return {
    storage: 'local',
    url: `${publicPrefix}/${filename}`,
    filename,
    localPath: dest,
    sizeBytes: file.size || (await fs.promises.stat(dest)).size,
    mime: file.mimetype,
  };
}

async function storeImage(file) {
  if (isCloudinaryConfigured()) {
    try {
      return await uploadToCloudinary(file, 'image', 'collective-lecture/images');
    } catch (err) {
      console.warn('[storage] Cloudinary image upload failed, falling back to local:', err.message);
    }
  }
  return storeLocally(file, IMAGE_DIR, '/uploads/images');
}

async function storeMaterial(file) {
  if (isCloudinaryConfigured()) {
    try {
      return await uploadToCloudinary(file, 'raw', 'collective-lecture/materials');
    } catch (err) {
      console.warn('[storage] Cloudinary material upload failed, falling back to local:', err.message);
    }
  }
  return storeLocally(file, MATERIAL_DIR, '/uploads/materials');
}

function resolveSafeLocalPath(baseDir, filename) {
  if (!filename) return null;
  const cleanName = path.basename(filename);
  const resolved = path.resolve(baseDir, cleanName);
  const relative = path.relative(baseDir, resolved);
  if (relative.startsWith('..') || path.isAbsolute(relative)) {
    return null;
  }
  return resolved;
}

function resolveImagePath(filename) {
  return resolveSafeLocalPath(IMAGE_DIR, filename);
}

function resolveMaterialPath(filename) {
  return resolveSafeLocalPath(MATERIAL_DIR, filename);
}

async function removeStoredMaterial(material) {
  if (!material) return;
  if (material.storageUrl && /^https?:\/\//i.test(material.storageUrl)) {
    return;
  }
  const localPath = resolveMaterialPath(material.filename || path.basename(material.storageUrl || ''));
  if (localPath) await safeUnlink(localPath);
}

module.exports = {
  UPLOAD_ROOT,
  IMAGE_DIR,
  MATERIAL_DIR,
  sanitizeFilename,
  safeUnlink,
  storeImage,
  storeMaterial,
  resolveImagePath,
  resolveMaterialPath,
  removeStoredMaterial,
};
