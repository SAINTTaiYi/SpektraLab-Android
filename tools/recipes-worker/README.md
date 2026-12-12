# Public recipe index (Cloudflare Worker + D1)

Live at **https://recipes.workshop.skin**, worker `spektralab-recipes`,
D1 `spektralab-logs` (table `recipes`). Source of truth: `worker.js` here.

## API
- `GET /health` → `{ok, recipes, last}`
- `GET /recipes?limit=60` → newest public rows
- `POST /recipes` → `{id,title,base,film,print,author,ts,params{...},swatches[4]}`
- `POST /recipes/{id}/use` → increments the real "套用" counter

## Notes
- Append-only: `INSERT OR IGNORE`; an id is never overwritten.
- Validation: title ≤48, author ≤24, 7 numbers clamped, 4 hex swatches, body ≤4096 B.
- Abuse guard: 120 submissions/hour and 20,000 rows total, no IP is stored.
- Publishing is a second explicit act in the app (投递单里的「上传到公开索引」).
  Only parameters and the author code leave the device; no photo, device id or location.
- Hiding a row: `UPDATE recipes SET hidden=1 WHERE id='…'` (D1 SQL / MCP).
