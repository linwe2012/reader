import {readFile, writeFile} from 'node:fs/promises';
import {dirname, isAbsolute, relative, resolve, sep} from 'node:path';
import {fileURLToPath} from 'node:url';

const directory = dirname(fileURLToPath(import.meta.url));
const repository = resolve(directory, '../..');
const outputArgument = process.argv[2];
if (!outputArgument || process.argv.length !== 3) {
  console.error('Usage: node docs/book-materials/build-demo.mjs <output.html>');
  process.exit(1);
}
const output = resolve(outputArgument);
const outputRelativeToRepo = relative(repository, output);
if (outputRelativeToRepo !== '..' && !outputRelativeToRepo.startsWith('..' + sep)
    && !isAbsolute(outputRelativeToRepo)) {
  console.error('Choose an output path outside the Reader repository.');
  process.exit(1);
}

// Preserve this order: study.js reads Object.values(embedded).
const files = {
  color1: 'color-1.jpg',
  color2: 'color-2.jpg',
  normal: 'normal-gl.jpg',
  roughness: 'roughness.jpg',
  occlusion: 'ambient-occlusion.jpg',
};
const maps = {};
for (const [key, filename] of Object.entries(files)) {
  const image = await readFile(resolve(directory, 'assets/book-pattern', filename));
  maps[key] = image.toString('base64');
}
const readDemo = name => readFile(resolve(directory, 'demo', name), 'utf8');
const template = await readDemo('index.template.html');
const css = await readDemo('study.css');
const js = (await readDemo('study.js')).replace('/*__MAPS__*/ {}', JSON.stringify(maps));
const html = template
  .replace('/*__STYLE__*/', () => css)
  .replace('/*__SCRIPT__*/', () => js);
await writeFile(output, html);
console.log(output);
