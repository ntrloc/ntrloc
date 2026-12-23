/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'
import istanbul from 'vite-plugin-istanbul'

// Built as ntrloc-admin-ui is (see its vite.config.js for the reasoning): relative asset paths, and a <base href> whose
// placeholder MountBasePathResourceTransformer replaces with the mount path (/ui/) at serve time.
const BASE_PATH_PLACEHOLDER = '__NTRLOC_UI_BASE_PATH__'

function injectBaseHrefPlaceholder(command) {
  return {
    name: 'inject-base-href-placeholder',
    transformIndexHtml(html) {
      const baseHref = command === 'build' ? BASE_PATH_PLACEHOLDER : '/'
      return html.replace('<head>', `<head>\n    <base href="${baseHref}">`)
    },
  }
}

export default defineConfig(({ command, mode }) => ({
  base: command === 'build' ? './' : '/',
  // `--mode coverage`: instrumented for the Selenium UI tests, into target/dist-coverage/; never what's bundled.
  plugins: [
    react(),
    injectBaseHrefPlaceholder(command),
    mode === 'coverage' && istanbul({ include: 'src/**', forceBuildInstrument: true }),
  ],
  build: {
    outDir: mode === 'coverage' ? 'target/dist-coverage' : 'target/dist',
    sourcemap: mode === 'coverage',
  },
  server: {
    // The admin UI's dev server is on 5173.
    port: 5174,
    proxy: {
      '/api': { target: 'http://localhost:9090', changeOrigin: true },
      '/logout': { target: 'http://localhost:9090', changeOrigin: true },
      '/login': { target: 'http://localhost:9090', changeOrigin: true },
    },
  },
}))
