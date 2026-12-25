// Test-only Node backend for TalkWasmTest. The actual player uses WebTalkWasm, not this process.
const readline = require('node:readline');
const modules = [];
const shared = new WebAssembly.Memory({initial: 17}); // env.mem of loop modules (TalkWasm.Store)
readline.createInterface({ input: process.stdin }).on('line', line => {
  try {
    const [command, ...args] = line.split(' ');
    if (command === 'compile') {
      const bytes = Buffer.from(args[0], 'base64');
      if (!WebAssembly.validate(bytes)) throw Error('invalid generated Wasm');
      modules.push(new WebAssembly.Instance(new WebAssembly.Module(bytes), {math: {pow: Math.pow, random: Math.random}, env: {mem: shared}}));
      console.log(modules.length - 1);
    } else if (command === 'run') {
      const exports = modules[Number(args.shift())].exports;
      const result = exports.run(...args.map(Number));
      console.log((Object.is(result, -0) ? '-0' : String(result)) + ' ' + exports.numeric.value);
    } else if (command === 'mem') { // a loop module: values into its memory from byte 0, run(), the memory back
      const exports = modules[Number(args.shift())].exports;
      const memory = new Float64Array(exports.mem.buffer, 0, args.length);
      memory.set(args.map(Number));
      const result = exports.run();
      console.log(result + ' ' + Array.from(memory).map(v => Object.is(v, -0) ? '-0' : String(v)).join(' '));
    } else if (command === 'ensure') {
      const need = Number(args[0]) - shared.buffer.byteLength;
      if (need > 0) shared.grow(Math.ceil(need / 65536));
      console.log('ok');
    } else if (command === 'put') { // put <address> <base64 of little-endian ints>
      const b = Buffer.from(args[1] || '', 'base64');
      new Uint8Array(shared.buffer, Number(args[0]), b.length).set(b);
      console.log('ok');
    } else if (command === 'get') { // get <address> <count>
      console.log(Buffer.from(new Uint8Array(shared.buffer, Number(args[0]), Number(args[1]) * 4)).toString('base64') || '-');
    } else if (command === 'shared') { // a loop module with pixels: undo() after a pass given back or a trap
      const exports = modules[Number(args.shift())].exports;
      new Float64Array(shared.buffer, 0, args.length).set(args.map(Number));
      let result;
      try { result = exports.run(); } catch (x) { if (!(x instanceof WebAssembly.RuntimeError)) throw x; result = NaN; }
      if (result !== result && exports.undo) exports.undo();
      const io = Array.from(new Float64Array(shared.buffer, 0, args.length));
      console.log(result + ' ' + io.map(v => Object.is(v, -0) ? '-0' : String(v)).join(' '));
    } else throw Error('unknown command');
  } catch (e) { console.log('ERROR ' + e.stack.replaceAll('\n', ' ')); }
});
