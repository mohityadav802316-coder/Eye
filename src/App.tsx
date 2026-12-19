/**
 * @license
 * SPDX-License-Identifier: Apache-2.0
 */

import { useEffect, useMemo, useState } from 'react';
import {
  Check,
  Copy,
  Download,
  FileCode2,
  FolderGit2,
  ShieldCheck,
  Terminal,
  AlertTriangle,
} from 'lucide-react';

interface ProjectFile {
  path: string;
  size: number;
  content: string;
}

interface ProjectManifest {
  projectName: string;
  packageName: string;
  minSdk: number;
  targetSdk: number;
  compileSdk: number;
  agpVersion: string;
  gradleVersion: string;
  kotlinVersion: string;
  composeBom: string;
  fileCount: number;
  zipSizeBytes: number;
  xmlCount: number;
  kotlinCount: number;
  shaderCount: number;
  testFileCount: number;
  uniformsVerified: string[];
  workflowValidated: boolean;
  errors: string[];
  warnings: string[];
  files: ProjectFile[];
}

type CategoryKey = 'all' | 'kotlin' | 'shaders' | 'ci' | 'gradle' | 'res' | 'docs';

function categorize(path: string): CategoryKey {
  if (path.endsWith('.glsl')) return 'shaders';
  if (path.startsWith('.github/')) return 'ci';
  if (path.endsWith('.kt')) return 'kotlin';
  if (path.endsWith('.gradle.kts') || path.endsWith('.toml') || path.endsWith('.properties') || path.startsWith('gradlew') || path.endsWith('.pro')) {
    return 'gradle';
  }
  if (path.includes('/res/') || path.endsWith('AndroidManifest.xml')) return 'res';
  return 'docs';
}

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  return `${(bytes / 1024).toFixed(1)} KB`;
}

export default function App() {
  const [manifest, setManifest] = useState<ProjectManifest | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [category, setCategory] = useState<CategoryKey>('all');
  const [selectedPath, setSelectedPath] = useState<string>(
    'app/src/main/res/raw/villain_eye_frag.glsl'
  );
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    let active = true;
    fetch('/project-manifest.json')
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`);
        return res.json() as Promise<ProjectManifest>;
      })
      .then((data) => {
        if (!active) return;
        setManifest(data);
        if (!data.files.some((f) => f.path === selectedPath) && data.files.length > 0) {
          setSelectedPath(data.files[0].path);
        }
      })
      .catch((err) => {
        if (!active) return;
        setLoadError(err instanceof Error ? err.message : 'Unable to load project manifest');
      });
    return () => {
      active = false;
    };
  }, []);

  const filteredFiles = useMemo(() => {
    if (!manifest) return [];
    if (category === 'all') return manifest.files;
    return manifest.files.filter((f) => categorize(f.path) === category);
  }, [manifest, category]);

  const activeFile = useMemo(() => {
    if (!manifest) return null;
    return manifest.files.find((f) => f.path === selectedPath) ?? filteredFiles[0] ?? null;
  }, [manifest, selectedPath, filteredFiles]);

  const handleCopy = async () => {
    if (!activeFile) return;
    try {
      await navigator.clipboard.writeText(activeFile.content);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1600);
    } catch {
      // Fallback if clipboard API is restricted
    }
  };

  const categories: { key: CategoryKey; label: string }[] = [
    { key: 'all', label: 'All' },
    { key: 'kotlin', label: 'Kotlin' },
    { key: 'shaders', label: 'GLSL' },
    { key: 'res', label: 'XML / Res' },
    { key: 'gradle', label: 'Gradle' },
    { key: 'ci', label: 'GitHub CI' },
    { key: 'docs', label: 'Docs' },
  ];

  return (
    <div className="min-h-screen bg-black text-zinc-100">
      {/* Top Bar */}
      <header className="border-b border-zinc-900 bg-zinc-950/90 backdrop-blur">
        <div className="mx-auto flex max-w-7xl flex-col gap-4 px-5 py-5 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <p className="font-mono text-[11px] font-semibold tracking-[0.28em] text-red-500">
              NEXUS · ANDROID SOURCE BUNDLE
            </p>
            <h1 className="mt-1 text-2xl font-semibold tracking-tight text-white">
              Villain Eye 3D Live Wallpaper
            </h1>
            <p className="mt-1 text-sm text-zinc-400">
              Dual-Mode Android APK Source: Villain Eye 3D + Offline AI 2D-to-3D Photo Parallax Converter (TFLite / Layered POM)
            </p>
          </div>

          <a
            href="/nexus-villain-eye-3d.zip"
            download="nexus-villain-eye-3d.zip"
            className="inline-flex shrink-0 items-center justify-center gap-2 rounded-lg border border-red-500/40 bg-red-600 px-5 py-3 font-mono text-xs font-semibold tracking-wider text-white transition hover:bg-red-500"
          >
            <Download className="h-4 w-4" />
            DOWNLOAD ANDROID PROJECT (.ZIP)
            {manifest && (
              <span className="ml-1 text-red-100/80">
                {formatBytes(manifest.zipSizeBytes)}
              </span>
            )}
          </a>
        </div>
      </header>

      <main className="mx-auto max-w-7xl space-y-6 px-5 py-6">
        {/* Honest Environment Notice */}
        <div className="flex items-start gap-3 rounded-xl border border-amber-500/25 bg-amber-950/15 px-4 py-3.5 text-sm text-amber-100/90">
          <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-amber-400" />
          <div className="space-y-1">
            <p className="font-medium text-amber-200">
              Build Environment Notice: No APK compiled inside this browser container
            </p>
            <p className="text-xs leading-relaxed text-amber-100/75">
              This workspace does not include Java JDK, Gradle, or the Android SDK, so it cannot directly output a compiled <code className="text-amber-200">.apk</code> binary here. The complete {manifest ? `${manifest.fileCount}-file` : ''} native Android Studio repository (with an automated GitHub Actions workflow) is packaged above for one-click download and APK compilation on GitHub or Android Studio.
            </p>
          </div>
        </div>

        {/* Summary Metrics */}
        {manifest && (
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
            <div className="rounded-xl border border-zinc-900 bg-zinc-950 p-4">
              <div className="font-mono text-[10px] tracking-widest text-zinc-500 uppercase">
                Repository Files
              </div>
              <div className="mt-1 font-mono text-2xl font-semibold text-white">
                {manifest.fileCount}
              </div>
              <div className="mt-1 text-xs text-zinc-500">
                {manifest.kotlinCount} Kotlin · {manifest.shaderCount} GLSL · {manifest.xmlCount} XML
              </div>
            </div>
            <div className="rounded-xl border border-zinc-900 bg-zinc-950 p-4">
              <div className="font-mono text-[10px] tracking-widest text-zinc-500 uppercase">
                Target Platform
              </div>
              <div className="mt-1 font-mono text-2xl font-semibold text-white">
                API {manifest.minSdk}–{manifest.targetSdk}
              </div>
              <div className="mt-1 text-xs text-zinc-500">
                Android 9+ · Moto G85 tuned
              </div>
            </div>
            <div className="rounded-xl border border-zinc-900 bg-zinc-950 p-4">
              <div className="font-mono text-[10px] tracking-widest text-zinc-500 uppercase">
                Toolchain
              </div>
              <div className="mt-1 font-mono text-2xl font-semibold text-white">
                AGP {manifest.agpVersion}
              </div>
              <div className="mt-1 text-xs text-zinc-500">
                Gradle {manifest.gradleVersion} · Kotlin {manifest.kotlinVersion}
              </div>
            </div>
            <div className="rounded-xl border border-zinc-900 bg-zinc-950 p-4">
              <div className="font-mono text-[10px] tracking-widest text-zinc-500 uppercase">
                Static Integrity Audit
              </div>
              <div className="mt-1 flex items-center gap-2 font-mono text-2xl font-semibold text-emerald-400">
                <ShieldCheck className="h-5 w-5" />
                {manifest.errors.length === 0 ? 'PASS' : `${manifest.errors.length} ERR`}
              </div>
              <div className="mt-1 text-xs text-zinc-500">
                {manifest.uniformsVerified.length} GLSL uniforms matched · CI YAML valid
              </div>
            </div>
          </div>
        )}

        {/* Steps to Obtain Real APK */}
        <section className="grid gap-3 rounded-xl border border-zinc-900 bg-zinc-950 p-5 md:grid-cols-3">
          <div className="space-y-1.5">
            <div className="flex items-center gap-2 font-mono text-[11px] font-semibold tracking-wider text-red-400">
              <FolderGit2 className="h-4 w-4" />
              1. EXTRACT &amp; PUSH TO GITHUB
            </div>
            <p className="text-xs leading-relaxed text-zinc-400">
              Unzip <code className="text-zinc-200">nexus-villain-eye-3d.zip</code> and push its contents (including hidden <code className="text-zinc-200">.github/workflows/android-build.yml</code>) to the <code className="text-zinc-200">main</code> branch of a new GitHub repository.
            </p>
          </div>
          <div className="space-y-1.5">
            <div className="flex items-center gap-2 font-mono text-[11px] font-semibold tracking-wider text-red-400">
              <Terminal className="h-4 w-4" />
              2. RUN GITHUB ACTIONS BUILD
            </div>
            <p className="text-xs leading-relaxed text-zinc-400">
              Actions automatically sets up JDK 17, Android SDK, and Gradle 8.9, runs <code className="text-zinc-200">testDebugUnitTest</code> and <code className="text-zinc-200">lintDebug</code>, builds debug &amp; release APKs, and attaches APKs on <code className="text-zinc-200">v*</code> tags.
            </p>
          </div>
          <div className="space-y-1.5">
            <div className="flex items-center gap-2 font-mono text-[11px] font-semibold tracking-wider text-red-400">
              <Download className="h-4 w-4" />
              3. DOWNLOAD &amp; SET WALLPAPER
            </div>
            <p className="text-xs leading-relaxed text-zinc-400">
              Download <code className="text-zinc-200">nexus-villain-eye-3d-debug.apk</code> from Artifacts (or Releases), install on your Android 9+ phone, open the app, and tap <strong className="text-zinc-200">APPLY WALLPAPER</strong>.
            </p>
          </div>
        </section>

        {/* Source Explorer */}
        <section className="overflow-hidden rounded-xl border border-zinc-900 bg-zinc-950">
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-zinc-900 px-4 py-3">
            <div className="flex flex-wrap items-center gap-1.5">
              {categories.map((cat) => (
                <button
                  key={cat.key}
                  onClick={() => setCategory(cat.key)}
                  className={`rounded-md px-2.5 py-1 font-mono text-[11px] font-medium transition ${
                    category === cat.key
                      ? 'bg-red-600 text-white'
                      : 'bg-zinc-900 text-zinc-400 hover:bg-zinc-800 hover:text-zinc-200'
                  }`}
                >
                  {cat.label}
                </button>
              ))}
            </div>

            {activeFile && (
              <div className="flex items-center gap-3">
                <span className="hidden font-mono text-[11px] text-zinc-500 sm:inline">
                  {formatBytes(activeFile.size)}
                </span>
                <button
                  onClick={handleCopy}
                  className="inline-flex items-center gap-1.5 rounded-md border border-zinc-800 bg-zinc-900 px-3 py-1 font-mono text-[11px] text-zinc-200 transition hover:border-red-500/40 hover:text-white"
                >
                  {copied ? <Check className="h-3.5 w-3.5 text-emerald-400" /> : <Copy className="h-3.5 w-3.5" />}
                  {copied ? 'COPIED' : 'COPY FILE'}
                </button>
              </div>
            )}
          </div>

          {loadError ? (
            <div className="p-8 text-center text-sm text-red-400">
              Failed to load source manifest: {loadError}
            </div>
          ) : (
            <div className="grid min-h-[520px] grid-cols-1 lg:grid-cols-[310px_1fr]">
              {/* File Tree */}
              <div className="max-h-[300px] overflow-y-auto border-b border-zinc-900 lg:max-h-[640px] lg:border-r lg:border-b-0">
                {filteredFiles.map((file) => {
                  const isActive = activeFile?.path === file.path;
                  return (
                    <button
                      key={file.path}
                      onClick={() => setSelectedPath(file.path)}
                      className={`flex w-full items-center gap-2 border-b border-zinc-900/60 px-3.5 py-2 text-left font-mono text-[11px] transition ${
                        isActive
                          ? 'bg-red-950/35 text-red-200'
                          : 'text-zinc-400 hover:bg-zinc-900/70 hover:text-zinc-200'
                      }`}
                    >
                      <FileCode2
                        className={`h-3.5 w-3.5 shrink-0 ${
                          isActive ? 'text-red-400' : 'text-zinc-600'
                        }`}
                      />
                      <span className="truncate">{file.path}</span>
                    </button>
                  );
                })}
              </div>

              {/* Code Viewer */}
              <div className="flex flex-col bg-black">
                {activeFile ? (
                  <>
                    <div className="border-b border-zinc-900 bg-zinc-950/70 px-4 py-2 font-mono text-[11px] text-zinc-400">
                      {activeFile.path}
                    </div>
                    <pre className="max-h-[596px] flex-1 overflow-auto p-4 font-mono text-xs leading-relaxed text-zinc-200">
                      <code>{activeFile.content}</code>
                    </pre>
                  </>
                ) : (
                  <div className="flex flex-1 items-center justify-center p-8 text-sm text-zinc-500">
                    Loading Android project files…
                  </div>
                )}
              </div>
            </div>
          )}
        </section>
      </main>
    </div>
  );
}
