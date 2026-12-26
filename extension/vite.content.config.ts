import { resolve } from "node:path";
import { defineConfig } from "vite";

export default defineConfig({
  base: "./",
  build: {
    outDir: "dist",
    emptyOutDir: false,
    target: "es2022",
    lib: {
      entry: resolve(__dirname, "src/content/video-sync.content.ts"),
      name: "StoodDubVideoSync",
      formats: ["iife"],
      fileName: () => "video-sync.content.js",
    },
    rollupOptions: {
      output: {
        inlineDynamicImports: true,
      },
    },
  },
});
