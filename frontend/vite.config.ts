import react from '@vitejs/plugin-react';
import { defineConfig, loadEnv } from 'vite';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), ['ORDER_API_TARGET', 'PAYMENT_API_TARGET']);
  const proxy = {
    '/api': env.ORDER_API_TARGET || 'http://localhost:8081',
    '/payment-api': {
      target: env.PAYMENT_API_TARGET || 'http://localhost:8082',
      rewrite: (path: string) => path.replace(/^\/payment-api(?=\/|$)/, '/api'),
    },
  };
  return { plugins: [react()], server: { proxy }, preview: { proxy } };
});
