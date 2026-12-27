/**
 * Safely recovers UTF-8 upload filenames that Multer/Busboy decoded as Latin-1
 * (e.g. "â€"" -> "–" or "—") while keeping valid ASCII and single-byte Latin-1 names intact.
 */
function decodeUploadFilename(name) {
  if (typeof name !== 'string' || !name) return name || '';

  let hasNonAscii = false;
  for (let i = 0; i < name.length; i += 1) {
    const code = name.charCodeAt(i);
    if (code > 0xff) {
      // Already contains Unicode beyond Latin-1; do not reinterpret.
      return name;
    }
    if (code > 0x7f) {
      hasNonAscii = true;
    }
  }
  if (!hasNonAscii) return name;

  const decoded = Buffer.from(name, 'latin1').toString('utf8');
  // Reject invalid UTF-8 sequences (preserves legitimate Latin-1 names like "café.pdf").
  if (decoded.includes('\ufffd')) return name;
  return decoded;
}

module.exports = {
  decodeUploadFilename,
};
