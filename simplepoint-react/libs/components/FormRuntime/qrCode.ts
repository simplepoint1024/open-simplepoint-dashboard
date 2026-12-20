/** Pure zero-dependency ISO/IEC 18004 QR Code (Byte mode, ECC Level L, Versions 1-10) SVG encoder. */

type VersionSpec = {
  version: number;
  size: number;
  ecPerBlock: number;
  g1Blocks: number;
  g1Data: number;
  g2Blocks: number;
  g2Data: number;
  alignment: readonly number[];
};

const VERSIONS: readonly VersionSpec[] = [
  {version: 1, size: 21, ecPerBlock: 7, g1Blocks: 1, g1Data: 19, g2Blocks: 0, g2Data: 0, alignment: []},
  {version: 2, size: 25, ecPerBlock: 10, g1Blocks: 1, g1Data: 34, g2Blocks: 0, g2Data: 0, alignment: [6, 18]},
  {version: 3, size: 29, ecPerBlock: 15, g1Blocks: 1, g1Data: 55, g2Blocks: 0, g2Data: 0, alignment: [6, 22]},
  {version: 4, size: 33, ecPerBlock: 20, g1Blocks: 1, g1Data: 80, g2Blocks: 0, g2Data: 0, alignment: [6, 26]},
  {version: 5, size: 37, ecPerBlock: 26, g1Blocks: 1, g1Data: 108, g2Blocks: 0, g2Data: 0, alignment: [6, 30]},
  {version: 6, size: 41, ecPerBlock: 18, g1Blocks: 2, g1Data: 68, g2Blocks: 0, g2Data: 0, alignment: [6, 34]},
  {version: 7, size: 45, ecPerBlock: 20, g1Blocks: 2, g1Data: 78, g2Blocks: 0, g2Data: 0, alignment: [6, 22, 38]},
  {version: 8, size: 49, ecPerBlock: 24, g1Blocks: 2, g1Data: 97, g2Blocks: 0, g2Data: 0, alignment: [6, 24, 42]},
  {version: 9, size: 53, ecPerBlock: 30, g1Blocks: 2, g1Data: 116, g2Blocks: 0, g2Data: 0, alignment: [6, 26, 46]},
  {version: 10, size: 57, ecPerBlock: 18, g1Blocks: 2, g1Data: 68, g2Blocks: 2, g2Data: 69, alignment: [6, 28, 50]},
];

export const QR_MAX_UTF8_BYTES = 271;

const GF_EXP = new Uint8Array(512);
const GF_LOG = new Uint8Array(256);
(() => {
  let x = 1;
  for (let i = 0; i < 255; i += 1) {
    GF_EXP[i] = x;
    GF_LOG[x] = i;
    x <<= 1;
    if (x & 0x100) x ^= 0x11d;
  }
  for (let i = 255; i < 512; i += 1) {
    GF_EXP[i] = GF_EXP[i - 255];
  }
})();

function gfMul(a: number, b: number): number {
  if (a === 0 || b === 0) return 0;
  return GF_EXP[GF_LOG[a] + GF_LOG[b]];
}

function rsGeneratorPoly(degree: number): Uint8Array {
  let poly = new Uint8Array([1]);
  for (let i = 0; i < degree; i += 1) {
    const next = new Uint8Array(poly.length + 1);
    const root = GF_EXP[i];
    for (let j = 0; j < poly.length; j += 1) {
      next[j] ^= poly[j];
      next[j + 1] ^= gfMul(poly[j], root);
    }
    poly = next;
  }
  return poly;
}

function rsComputeEcc(data: Uint8Array, ecCount: number): Uint8Array {
  const gen = rsGeneratorPoly(ecCount);
  const rem = new Uint8Array(ecCount);
  for (let i = 0; i < data.length; i += 1) {
    const factor = data[i] ^ rem[0];
    rem.copyWithin(0, 1);
    rem[ecCount - 1] = 0;
    if (factor !== 0) {
      for (let j = 0; j < ecCount; j += 1) {
        rem[j] ^= gfMul(gen[j + 1], factor);
      }
    }
  }
  return rem;
}

function selectVersion(byteLength: number): VersionSpec {
  for (const spec of VERSIONS) {
    const totalDataBytes = spec.g1Blocks * spec.g1Data + spec.g2Blocks * spec.g2Data;
    const countBits = spec.version >= 10 ? 16 : 8;
    const maxPayloadBytes = Math.floor((totalDataBytes * 8 - 4 - countBits) / 8);
    if (byteLength <= maxPayloadBytes) return spec;
  }
  return VERSIONS[VERSIONS.length - 1];
}

function encodeDataCodewords(bytes: Uint8Array, spec: VersionSpec): Uint8Array {
  const totalDataBytes = spec.g1Blocks * spec.g1Data + spec.g2Blocks * spec.g2Data;
  const countBits = spec.version >= 10 ? 16 : 8;
  const maxBytes = Math.floor((totalDataBytes * 8 - 4 - countBits) / 8);
  const payload = bytes.length > maxBytes ? bytes.subarray(0, maxBytes) : bytes;

  const bits: number[] = [];
  const pushBits = (value: number, width: number) => {
    for (let i = width - 1; i >= 0; i -= 1) bits.push((value >>> i) & 1);
  };
  pushBits(0b0100, 4);
  pushBits(payload.length, countBits);
  for (let i = 0; i < payload.length; i += 1) pushBits(payload[i], 8);

  const capacityBits = totalDataBytes * 8;
  const terminator = Math.min(4, capacityBits - bits.length);
  for (let i = 0; i < terminator; i += 1) bits.push(0);
  while (bits.length % 8 !== 0) bits.push(0);

  const codewords = new Uint8Array(totalDataBytes);
  let byteIndex = 0;
  for (let i = 0; i < bits.length; i += 8) {
    let value = 0;
    for (let j = 0; j < 8; j += 1) value = (value << 1) | bits[i + j];
    codewords[byteIndex] = value;
    byteIndex += 1;
  }
  const padBytes = [0xec, 0x11];
  let padIdx = 0;
  while (byteIndex < totalDataBytes) {
    codewords[byteIndex] = padBytes[padIdx % 2];
    byteIndex += 1;
    padIdx += 1;
  }
  return codewords;
}

function interleaveBlocks(data: Uint8Array, spec: VersionSpec): Uint8Array {
  const dataBlocks: Uint8Array[] = [];
  const ecBlocks: Uint8Array[] = [];
  let offset = 0;
  for (let i = 0; i < spec.g1Blocks; i += 1) {
    const block = data.subarray(offset, offset + spec.g1Data);
    offset += spec.g1Data;
    dataBlocks.push(block);
    ecBlocks.push(rsComputeEcc(block, spec.ecPerBlock));
  }
  for (let i = 0; i < spec.g2Blocks; i += 1) {
    const block = data.subarray(offset, offset + spec.g2Data);
    offset += spec.g2Data;
    dataBlocks.push(block);
    ecBlocks.push(rsComputeEcc(block, spec.ecPerBlock));
  }
  const maxDataLen = Math.max(spec.g1Data, spec.g2Data);
  const totalBytes = data.length + (spec.g1Blocks + spec.g2Blocks) * spec.ecPerBlock;
  const out = new Uint8Array(totalBytes);
  let cursor = 0;
  for (let col = 0; col < maxDataLen; col += 1) {
    for (const block of dataBlocks) {
      if (col < block.length) {
        out[cursor] = block[col];
        cursor += 1;
      }
    }
  }
  for (let col = 0; col < spec.ecPerBlock; col += 1) {
    for (const block of ecBlocks) {
      out[cursor] = block[col];
      cursor += 1;
    }
  }
  return out;
}

function computeFormatBits(mask: number): number {
  const data = (0b01 << 3) | (mask & 0b111);
  let rem = data << 10;
  for (let i = 14; i >= 10; i -= 1) {
    if (rem & (1 << i)) rem ^= 0x537 << (i - 10);
  }
  return ((data << 10) | rem) ^ 0x5412;
}

function computeVersionBits(version: number): number {
  let rem = version << 12;
  for (let i = 17; i >= 12; i -= 1) {
    if (rem & (1 << i)) rem ^= 0x1f25 << (i - 12);
  }
  return (version << 12) | rem;
}

function placeFunctionPatterns(spec: VersionSpec): {modules: boolean[][]; reserved: boolean[][]} {
  const {size} = spec;
  const modules = Array.from({length: size}, () => Array<boolean>(size).fill(false));
  const reserved = Array.from({length: size}, () => Array<boolean>(size).fill(false));
  const setFn = (row: number, col: number, dark: boolean) => {
    if (row < 0 || row >= size || col < 0 || col >= size) return;
    modules[row][col] = dark;
    reserved[row][col] = true;
  };

  const drawFinder = (top: number, left: number) => {
    for (let dy = -1; dy <= 7; dy += 1) {
      for (let dx = -1; dx <= 7; dx += 1) {
        const inside = dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6;
        const border = dx === 0 || dx === 6 || dy === 0 || dy === 6;
        const core = dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4;
        setFn(top + dy, left + dx, inside && (border || core));
      }
    }
  };
  drawFinder(0, 0);
  drawFinder(0, size - 7);
  drawFinder(size - 7, 0);

  for (let i = 8; i < size - 8; i += 1) {
    setFn(6, i, i % 2 === 0);
    setFn(i, 6, i % 2 === 0);
  }

  const centers = spec.alignment;
  for (let rIdx = 0; rIdx < centers.length; rIdx += 1) {
    for (let cIdx = 0; cIdx < centers.length; cIdx += 1) {
      const isCorner =
        (rIdx === 0 && cIdx === 0) ||
        (rIdx === 0 && cIdx === centers.length - 1) ||
        (rIdx === centers.length - 1 && cIdx === 0);
      if (isCorner) continue;
      const cr = centers[rIdx];
      const cc = centers[cIdx];
      for (let dy = -2; dy <= 2; dy += 1) {
        for (let dx = -2; dx <= 2; dx += 1) {
          const dist = Math.max(Math.abs(dx), Math.abs(dy));
          setFn(cr + dy, cc + dx, dist !== 1);
        }
      }
    }
  }

  for (let i = 0; i <= 8; i += 1) {
    if (i !== 6) {
      reserved[8][i] = true;
      reserved[i][8] = true;
    }
  }
  for (let i = size - 8; i < size; i += 1) {
    reserved[8][i] = true;
    reserved[i][8] = true;
  }
  setFn(size - 8, 8, true);

  if (spec.version >= 7) {
    const bits = computeVersionBits(spec.version);
    for (let i = 0; i < 18; i += 1) {
      const dark = ((bits >>> i) & 1) === 1;
      const row = Math.floor(i / 3);
      const col = size - 11 + (i % 3);
      setFn(row, col, dark);
      setFn(col, row, dark);
    }
  }
  return {modules, reserved};
}

function writeFormatBits(modules: boolean[][], mask: number): void {
  const size = modules.length;
  const bits = computeFormatBits(mask);
  const bit = (index: number) => ((bits >>> index) & 1) === 1;
  const topLeftCoords: readonly [number, number][] = [
    [0, 8],
    [1, 8],
    [2, 8],
    [3, 8],
    [4, 8],
    [5, 8],
    [7, 8],
    [8, 8],
    [8, 7],
    [8, 5],
    [8, 4],
    [8, 3],
    [8, 2],
    [8, 1],
    [8, 0],
  ];
  for (let i = 0; i < 15; i += 1) {
    const [r, c] = topLeftCoords[i];
    modules[r][c] = bit(i);
  }
  for (let i = 0; i < 8; i += 1) {
    modules[8][size - 1 - i] = bit(i);
  }
  for (let i = 8; i < 15; i += 1) {
    modules[size - 15 + i][8] = bit(i);
  }
}

function maskPredicate(mask: number, row: number, col: number): boolean {
  switch (mask) {
    case 0:
      return (row + col) % 2 === 0;
    case 1:
      return row % 2 === 0;
    case 2:
      return col % 3 === 0;
    case 3:
      return (row + col) % 3 === 0;
    case 4:
      return (Math.floor(row / 2) + Math.floor(col / 3)) % 2 === 0;
    case 5:
      return ((row * col) % 2) + ((row * col) % 3) === 0;
    case 6:
      return (((row * col) % 2) + ((row * col) % 3)) % 2 === 0;
    default:
      return (((row + col) % 2) + ((row * col) % 3)) % 2 === 0;
  }
}

function penaltyScore(modules: boolean[][]): number {
  const size = modules.length;
  let score = 0;
  let darkCount = 0;

  for (let r = 0; r < size; r += 1) {
    let runRow = 1;
    let runCol = 1;
    for (let c = 0; c < size; c += 1) {
      if (modules[r][c]) darkCount += 1;
      if (c > 0) {
        if (modules[r][c] === modules[r][c - 1]) {
          runRow += 1;
          if (runRow === 5) score += 3;
          else if (runRow > 5) score += 1;
        } else {
          runRow = 1;
        }
        if (modules[c][r] === modules[c - 1][r]) {
          runCol += 1;
          if (runCol === 5) score += 3;
          else if (runCol > 5) score += 1;
        } else {
          runCol = 1;
        }
      }
      if (r < size - 1 && c < size - 1) {
        const v = modules[r][c];
        if (v === modules[r][c + 1] && v === modules[r + 1][c] && v === modules[r + 1][c + 1]) {
          score += 3;
        }
      }
    }
  }
  const balance = Math.abs(Math.trunc((darkCount * 100) / (size * size)) - 50);
  score += Math.trunc(balance / 5) * 10;
  return score;
}

export type QrCodeMatrix = {
  version: number;
  size: number;
  modules: boolean[][];
  svgPath: string;
};

/** Generates a deterministic ISO/IEC 18004 QR Code matrix and compact SVG path. */
export function generateQrCode(text: string): QrCodeMatrix {
  const bytes = new TextEncoder().encode(text);
  const spec = selectVersion(bytes.length);
  const codewords = interleaveBlocks(encodeDataCodewords(bytes, spec), spec);
  const {modules: base, reserved} = placeFunctionPatterns(spec);
  const {size} = spec;

  let bitIndex = 0;
  const totalBits = codewords.length * 8;
  let upward = true;
  for (let col = size - 1; col >= 1; col -= 2) {
    if (col === 6) col -= 1;
    for (let step = 0; step < size; step += 1) {
      const row = upward ? size - 1 - step : step;
      for (let delta = 0; delta < 2; delta += 1) {
        const c = col - delta;
        if (reserved[row][c]) continue;
        const dark = bitIndex < totalBits ? ((codewords[bitIndex >>> 3] >>> (7 - (bitIndex & 7))) & 1) === 1 : false;
        base[row][c] = dark;
        bitIndex += 1;
      }
    }
    upward = !upward;
  }

  let bestMask = 0;
  let bestScore = Number.POSITIVE_INFINITY;
  let bestModules = base;

  for (let mask = 0; mask < 8; mask += 1) {
    const candidate = base.map((row, r) =>
      row.map((cell, c) => (reserved[r][c] ? cell : maskPredicate(mask, r, c) ? !cell : cell)),
    );
    writeFormatBits(candidate, mask);
    const score = penaltyScore(candidate);
    if (score < bestScore) {
      bestScore = score;
      bestMask = mask;
      bestModules = candidate;
    }
  }

  writeFormatBits(bestModules, bestMask);
  const segments: string[] = [];
  for (let r = 0; r < size; r += 1) {
    let c = 0;
    while (c < size) {
      if (!bestModules[r][c]) {
        c += 1;
        continue;
      }
      const start = c;
      while (c < size && bestModules[r][c]) c += 1;
      segments.push(`M${start} ${r}h${c - start}v1h-${c - start}z`);
    }
  }

  return {
    version: spec.version,
    size,
    modules: bestModules,
    svgPath: segments.join(''),
  };
}
