/** @type {import('tailwindcss').Config} */
export default {
  content: [
    './index.html',
    './src/**/*.{vue,js,ts,jsx,tsx}',
  ],
  darkMode: 'class',
  theme: {
    extend: {
      colors: {
        'dark-bg': '#0f172a',       // slate-900
        'dark-card': '#1e293b',     // slate-800
        'dark-border': '#334155',   // slate-700
      },
    },
  },
  plugins: [],
}
