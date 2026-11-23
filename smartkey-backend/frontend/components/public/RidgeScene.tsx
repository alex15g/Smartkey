//decorative landscape drawn in code, used where there is no photograph to show
const WIDTH = 720;
const HEIGHT = 640;

//a jagged ridge line built from two sine waves, deterministic so server and client render the same path
function ridge(base: number, amplitude: number, phase: number): string {
  const points: string[] = [];
  for (let x = 0; x <= WIDTH; x += 40) {
    const y = base - amplitude * (0.55 + 0.3 * Math.sin(x / 95 + phase) + 0.15 * Math.sin(x / 31 + phase * 2));
    points.push(`${x},${y.toFixed(1)}`);
  }
  return `M0,${HEIGHT} L${points.join(" L")} L${WIDTH},${HEIGHT} Z`;
}

//a row of fir trees along the bottom edge
function firs(): string {
  const trees: string[] = [];
  for (let index = 0, x = 6; x < WIDTH + 30; index += 1, x += 34) {
    const height = 70 + 34 * Math.abs(Math.sin(index * 1.7));
    const base = HEIGHT - 40 + 8 * Math.sin(index * 0.9);
    trees.push(`M${x - 17},${base} L${x},${base - height} L${x + 17},${base} Z`);
  }
  return `${trees.join(" ")} M0,${HEIGHT - 40} H${WIDTH} V${HEIGHT} H0 Z`;
}

export function RidgeScene({ className }: { className?: string }) {
  return <svg className={className} viewBox={`0 0 ${WIDTH} ${HEIGHT}`} preserveAspectRatio="xMidYMax slice" aria-hidden="true" focusable="false">
    <rect width={WIDTH} height={HEIGHT} fill="#ebd9bf" />
    <circle cx="470" cy="190" r="72" fill="#b4653a" />
    <path d={ridge(360, 120, 0.4)} fill="#7c9484" />
    <path d={ridge(450, 100, 2.1)} fill="#47685a" />
    <path d={ridge(540, 80, 4.0)} fill="#2a4a3c" />
    <path d={firs()} fill="#12231c" />
  </svg>;
}
