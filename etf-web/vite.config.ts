import {defineConfig} from 'vite'
import vue from '@vitejs/plugin-vue'
export default defineConfig({
  base: './',
  plugins:[vue()],
  server:{proxy:{'^/(api/|login|logout)':'http://127.0.0.1:18660'}}
})
