import react from '@vitejs/plugin-react';
import { defineConfig, loadEnv } from 'vite';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), 'ORDER_API_TARGET');
  const proxy = { '/api': env.ORDER_API_TARGET || 'http://localhost:8081' };
  return { plugins: [react()], server: { proxy }, preview: { proxy } };
});
