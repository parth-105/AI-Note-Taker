# IBM Docling Microservice on Google Colab

This folder provides a ready-to-upload Colab notebook (`docling_colab_server.ipynb`) that runs **IBM Docling** behind FastAPI and exposes it over a free **Cloudflare Quick Tunnel** (`https://*.trycloudflare.com`).

## Steps

1. Open [Google Colab](https://colab.research.google.com/) and upload `colab/docling_colab_server.ipynb`.
2. Switch runtime to **T4 GPU**: `Runtime → Change runtime type → T4 GPU`.
3. Run **Cell 1** to install `docling`, FastAPI dependencies, pre-download Docling models, and install `cloudflared`.
4. Run **Cell 2** to write `server.py` (supports `.pdf`, `.pptx`, `.png`, `.jpg`, `.jpeg`, `.webp`, `.docx`, protects `/extract` with `x-api-key`, and caps concurrency at `2`).
5. In **Cell 3**, set:
   - `DOCLING_API_KEY` to match `DOCLING_API_KEY` in `backend/.env`.
   - `BACKEND_REGISTER_URL` (optional) to your reachable backend endpoint, e.g. `https://your-backend.example.com/api/system/docling-url`.
6. Run **Cell 3**. Keep the cell running during your demo.
   - If `BACKEND_REGISTER_URL` is configured, Colab automatically pushes the fresh `trycloudflare.com` URL to MongoDB (`SystemConfig` key `docling_api_url`) — no `.env` edits needed on restarts.
   - Otherwise, copy the printed `BASE URL` into `DOCLING_API_URL` in `backend/.env` or send:
     ```bash
     curl -X PUT http://localhost:4000/api/system/docling-url \
       -H "Content-Type: application/json" \
       -H "x-api-key: my-college-demo-key" \
       -d '{"url":"https://your-tunnel.trycloudflare.com"}'
     ```

## Health & Fallback

- Check live status via `GET /api/system/docling-status` (using `x-api-key` or a Faculty Bearer JWT).
- Whenever Colab is stopped, unreachable, disabled (`DOCLING_ENABLED=false`), or times out (`DOCLING_TIMEOUT_MS=90000`), the Node backend automatically falls back to local `pdf-parse` / `jszip` / `tesseract.js`.
