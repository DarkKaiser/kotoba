import fs from 'node:fs';
import path from 'node:path';

const batchDir = process.argv[2] || 'C:/Users/darkk/.gemini/antigravity/brain/79361525-e65c-4fef-ae8e-c7ad78d86156/scratch/batches';
const outFile = path.resolve(process.cwd(), 'data/seeds/words.json');

const manifest = JSON.parse(fs.readFileSync(path.join(batchDir, 'manifest.json'), 'utf8'));
const allWords = [];
const missingBatches = [];

for (const b of manifest.batches) {
  const outPath = path.join(batchDir, `out_${b.batchId}.json`);
  if (!fs.existsSync(outPath)) {
    missingBatches.push(b.batchId);
    continue;
  }
  const items = JSON.parse(fs.readFileSync(outPath, 'utf8'));
  allWords.push(...items);
}

fs.mkdirSync(path.dirname(outFile), { recursive: true });
fs.writeFileSync(outFile, JSON.stringify(allWords, null, 2), 'utf8');

const byLevel = {};
for (const w of allWords) {
  byLevel[w.jlpt_level] = (byLevel[w.jlpt_level] || 0) + 1;
}

console.log(`Merged ${allWords.length}/${manifest.total} words -> ${outFile}`);
console.log('By JLPT:', byLevel);
if (missingBatches.length > 0) {
  console.error('Missing batches:', missingBatches);
  process.exit(1);
}
