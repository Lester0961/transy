import {
  ACESFilmicToneMapping,
  BackSide,
  CanvasTexture,
  Color,
  Group,
  InstancedBufferAttribute,
  InstancedMesh,
  Matrix4,
  Mesh,
  MeshBasicMaterial,
  MeshPhysicalMaterial,
  PerspectiveCamera,
  PlaneGeometry,
  PMREMGenerator,
  Quaternion,
  Scene,
  SphereGeometry,
  SRGBColorSpace,
  Vector3,
  WebGLRenderer,
} from 'three';
import { RoundedBoxGeometry } from 'three/examples/jsm/geometries/RoundedBoxGeometry.js';

/** One glass bar in CSS pixels: centre, width, height and depth. */
export interface Fin {
  x: number;
  y: number;
  w: number;
  h: number;
  d: number;
}

export interface Frame {
  fins: Fin[];
  /** Screen centre of the waveform; the bars turn about it. */
  cx: number;
  cy: number;
  yaw: number;
  pitch: number;
  /** Per bar: light passing through it, 0 to 1. */
  glow: Float32Array;
  /** Per bar: 0 before the voice reaches it, 1 after. */
  played: Float32Array;
  shadow: number;
  /** How far the bars have settled into the app's timeline, 0 to 1. */
  ink: number;
  /** The app screenshot behind the bars, by its top left corner; null while out of sight. */
  screen: { x: number; y: number; w: number; h: number } | null;
}

const NIGHT = 0x0b1412;
const FOV = 20;
const BOX = 10;
const RADIUS = 2.4;
const DEPTH_BEHIND = 320;
const SCREEN_DEPTH = 24;

function softStudio(renderer: WebGLRenderer) {
  const room = new Scene();
  room.add(new Mesh(new SphereGeometry(50, 32, 16), new MeshBasicMaterial({ color: 0x14211e, side: BackSide })));
  const light = (w: number, h: number, x: number, y: number, z: number, color: number, power: number) => {
    const panel = new Mesh(new PlaneGeometry(w, h), new MeshBasicMaterial({ color: new Color(color).multiplyScalar(power) }));
    panel.position.set(x, y, z);
    panel.lookAt(0, 0, 0);
    room.add(panel);
  };
  light(40, 10, 0, 30, 10, 0xffffff, 4); // the large soft box overhead
  light(6, 36, -32, 4, 18, 0xcdeee6, 3);
  light(4, 30, 34, -2, 12, 0xffffff, 2);
  light(30, 3, 4, -14, 30, 0x7ccfc0, 1.4);
  // Behind the viewer, so that faces turned to the front have something to reflect.
  light(26, 5, -10, 16, 44, 0xe6faf4, 2.2);
  light(44, 2, 6, -4, 46, 0x7ccfc0, 1.2);
  const generator = new PMREMGenerator(renderer);
  const map = generator.fromScene(room, 0.03).texture;
  generator.dispose();
  return map;
}

/** What the glass bends: a dim room with a few soft bands of light, fading into the page's own night. */
function backdropTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = 1024;
  canvas.height = 512;
  const g = canvas.getContext('2d')!;
  g.fillStyle = '#0b1412';
  g.fillRect(0, 0, 1024, 512);
  // Squashed, so that the light has faded out before the edges of the plane.
  g.save();
  g.translate(512, 256);
  g.scale(1, 0.5);
  g.translate(-512, -256);
  const pool = g.createRadialGradient(512, 256, 0, 512, 256, 500);
  pool.addColorStop(0, 'rgba(54, 124, 106, 0.85)');
  pool.addColorStop(1, 'rgba(11, 20, 18, 0)');
  g.fillStyle = pool;
  g.fillRect(0, -256, 1024, 1024);
  g.restore();
  g.filter = 'blur(9px)';
  const band = (y: number, height: number, style: string, from: number, to: number) => {
    const fade = g.createLinearGradient(from, 0, to, 0);
    fade.addColorStop(0, 'rgba(0,0,0,0)');
    fade.addColorStop(0.5, style);
    fade.addColorStop(1, 'rgba(0,0,0,0)');
    g.fillStyle = fade;
    g.fillRect(from, y, to - from, height);
  };
  band(214, 14, 'rgba(232, 255, 248, 0.95)', 60, 940);
  band(290, 30, 'rgba(124, 207, 192, 0.85)', 160, 1020);
  band(168, 8, 'rgba(124, 207, 192, 0.7)', 0, 660);
  band(250, 6, 'rgba(232, 255, 248, 0.6)', 380, 1024);
  band(344, 8, 'rgba(232, 255, 248, 0.5)', 240, 860);
  const texture = new CanvasTexture(canvas);
  texture.colorSpace = SRGBColorSpace;
  return texture;
}

/** The screenshot with rounded corners and without its own waveform: the glass bars take that place. */
function screenTexture(image: HTMLImageElement, bar: { left: number; top: number; width: number; height: number }, source: number) {
  const canvas = document.createElement('canvas');
  canvas.width = image.naturalWidth;
  canvas.height = image.naturalHeight;
  const g = canvas.getContext('2d')!;
  g.beginPath();
  g.roundRect(0, 0, canvas.width, canvas.height, canvas.width * 0.1);
  g.clip();
  g.drawImage(image, 0, 0);
  const k = canvas.width / source;
  const [r, gr, b] = g.getImageData(Math.round(bar.left * k) + 1, Math.round(bar.top * k) - 3, 1, 1).data;
  g.fillStyle = `rgb(${r} ${gr} ${b})`;
  g.fillRect(bar.left * k - 2, bar.top * k, bar.width * k + 4, bar.height * k);
  const texture = new CanvasTexture(canvas);
  texture.colorSpace = SRGBColorSpace;
  texture.anisotropy = 8;
  return texture;
}

function shadowTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = 256;
  const g = canvas.getContext('2d')!;
  const blob = g.createRadialGradient(128, 128, 0, 128, 128, 128);
  blob.addColorStop(0, 'rgba(0,0,0,0.65)');
  blob.addColorStop(1, 'rgba(0,0,0,0)');
  g.fillStyle = blob;
  g.fillRect(0, 0, 256, 256);
  return new CanvasTexture(canvas);
}

export function createGlass(canvas: HTMLCanvasElement, count: number) {
  const renderer = new WebGLRenderer({ canvas, antialias: true, powerPreference: 'high-performance' });
  renderer.setClearColor(NIGHT, 1);
  renderer.toneMapping = ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.15;
  renderer.transmissionResolutionScale = 0.6;

  const scene = new Scene();
  scene.environment = softStudio(renderer);
  const camera = new PerspectiveCamera(FOV, 1, 10, 30_000);

  const backdrop = new Mesh(new PlaneGeometry(1, 1), new MeshBasicMaterial({ map: backdropTexture(), toneMapped: false }));
  scene.add(backdrop);
  const shadow = new Mesh(
    new PlaneGeometry(1, 1),
    new MeshBasicMaterial({ map: shadowTexture(), transparent: true, depthWrite: false }),
  );
  scene.add(shadow);

  const screen = new Mesh(new PlaneGeometry(1, 1), new MeshBasicMaterial({ alphaTest: 0.5, toneMapped: false }));
  screen.visible = false;
  scene.add(screen);

  // A small rounded box, stretched in the shader so that every size keeps the same soft corner.
  const geometry = new RoundedBoxGeometry(BOX, BOX, BOX, 3, RADIUS);
  const half = new InstancedBufferAttribute(new Float32Array(count * 3), 3);
  const glow = new InstancedBufferAttribute(new Float32Array(count), 1);
  geometry.setAttribute('aHalf', half);
  geometry.setAttribute('aGlow', glow);

  const material = new MeshPhysicalMaterial({
    color: 0xffffff,
    roughness: 0.08,
    metalness: 0,
    transmission: 1,
    thickness: 22,
    ior: 1.52,
    attenuationColor: new Color(0x9fe6d6),
    attenuationDistance: 140,
    clearcoat: 1,
    clearcoatRoughness: 0.05,
    envMapIntensity: 2,
  });
  material.onBeforeCompile = (shader) => {
    shader.vertexShader = shader.vertexShader
      .replace('#include <common>', '#include <common>\nattribute vec3 aHalf;\nattribute float aGlow;\nvarying float vGlow;\nvarying float vUp;')
      .replace(
        '#include <begin_vertex>',
        `#include <begin_vertex>\ntransformed += sign(position) * (aHalf - vec3(${(BOX / 2).toFixed(1)}));\nvGlow = aGlow;\nvUp = transformed.y / aHalf.y;`,
      );
    shader.fragmentShader = shader.fragmentShader
      .replace('#include <common>', '#include <common>\nvarying float vGlow;\nvarying float vUp;')
      .replace(
        '#include <emissivemap_fragment>',
        // Bright rounded edges and a little light caught at both ends, as cast glass has, plus the voice passing through.
        `#include <emissivemap_fragment>
        float rim = pow(1.0 - clamp(dot(normal, normalize(vViewPosition)), 0.0, 1.0), 1.6);
        float ends = smoothstep(0.35, 1.0, abs(vUp));
        totalEmissiveRadiance += vec3(0.36, 0.78, 0.68) * (rim * 0.85 + ends * 0.22 + 0.035) * diffuseColor.rgb;
        totalEmissiveRadiance += vGlow * vec3(0.36, 0.92, 0.78);`,
      );
  };

  const bars = new InstancedMesh(geometry, material, count);
  bars.frustumCulled = false;
  const group = new Group();
  group.add(bars);
  scene.add(group);

  const clear = new Color(0xffffff);
  const deep = new Color(0x69c7b4);
  const tint = new Color();
  const settled = new Color(0x2f8f7e);
  const matrix = new Matrix4();
  const at = new Vector3();
  const scale = new Vector3();
  const upright = new Quaternion();
  let width = 1;
  let height = 1;
  let distance = 1;

  return {
    setScreen(image: HTMLImageElement, bar: { left: number; top: number; width: number; height: number }, source: number) {
      screen.material.map = screenTexture(image, bar, source);
      screen.material.needsUpdate = true;
    },

    resize(w: number, h: number, ratio: number) {
      width = w;
      height = h;
      renderer.setPixelRatio(ratio);
      renderer.setSize(w, h, false);
      // Far enough that one unit at the front is one CSS pixel, so bars can be placed like page elements.
      distance = h / 2 / Math.tan((FOV * Math.PI) / 360);
      camera.aspect = w / h;
      camera.position.set(0, 0, distance);
      camera.updateProjectionMatrix();
    },

    render(frame: Frame) {
      const originX = frame.cx - width / 2;
      const originY = height / 2 - frame.cy;
      group.position.set(originX, originY, 0);
      group.rotation.set(frame.pitch, frame.yaw, 0);

      frame.fins.forEach((fin, i) => {
        const k = Math.min(1, Math.max(0.2, Math.min(fin.w, fin.d) / (RADIUS * 3)));
        const min = RADIUS;
        half.setXYZ(i, Math.max(fin.w / 2 / k, min), Math.max(fin.h / 2 / k, min), Math.max(fin.d / 2 / k, min));
        at.set(fin.x - frame.cx, frame.cy - fin.y, 0);
        matrix.compose(at, upright, scale.setScalar(k));
        bars.setMatrixAt(i, matrix);
        bars.setColorAt(i, tint.copy(clear).lerp(deep, frame.played[i]).lerp(settled, frame.ink));
        glow.setX(i, frame.glow[i]);
      });
      half.needsUpdate = true;
      glow.needsUpdate = true;
      bars.instanceMatrix.needsUpdate = true;
      bars.instanceColor!.needsUpdate = true;

      const back = (distance + DEPTH_BEHIND) / distance;
      backdrop.position.set(0, originY * back, -DEPTH_BEHIND);
      backdrop.scale.set(width * back * 1.15, Math.max(height, width * 0.5) * back * 1.15, 1);
      const tallest = frame.fins.reduce((max, f) => Math.max(max, f.h), 0);
      shadow.position.set(originX, originY - tallest / 2 - 34, -60);
      shadow.scale.set(width * 0.92, 70, 1);
      shadow.material.opacity = frame.shadow;

      screen.visible = !!frame.screen && !!screen.material.map;
      if (frame.screen) {
        const { x, y, w, h } = frame.screen;
        // Pushed back behind the bars, and scaled so that it still covers the same pixels.
        const far = (distance + SCREEN_DEPTH) / distance;
        screen.position.set((x + w / 2 - width / 2) * far, (height / 2 - y - h / 2) * far, -SCREEN_DEPTH);
        screen.scale.set(w * far, h * far, 1);
      }

      renderer.render(scene, camera);
    },

    /** For slow computers: no refraction, just lit translucent bars. */
    simplify() {
      material.transmission = 0;
      material.transparent = true;
      material.opacity = 0.7;
      material.color.set(0x9fe6d6);
      material.needsUpdate = true;
    },
  };
}
