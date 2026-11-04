import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    // Preserve the browser floor from the previous build when changing bundlers.
    target: ['chrome107', 'edge107', 'firefox104', 'safari16'],
    rolldownOptions: {
      output: {
        codeSplitting: {
          groups: [
            { name: 'react-vendor', test: /[/\\]node_modules[/\\](?:react|react-dom)[/\\]/ },
            { name: 'markdown-vendor', test: /[/\\]node_modules[/\\](?:react-markdown|remark-gfm)[/\\]/ },
            { name: 'liquid-glass-vendor', test: /[/\\]node_modules[/\\]liquid-glass-react[/\\]/ }
          ]
        }
      }
    }
  }
});
