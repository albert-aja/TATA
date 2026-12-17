/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{js,ts,jsx,tsx}'],
  theme: {
    extend: {
      colors: {
        sky: {50:'#eef3f8',100:'#d9e4ef',200:'#b3c8de',300:'#86a5c6',400:'#4d6f94',500:'#2a4a6d',600:'#152b43',700:'#0f2033',800:'#0a1624',900:'#070f18',950:'#04090e'},
        blue: {50:'#eef3f8',100:'#d9e4ef',200:'#b3c8de',300:'#86a5c6',400:'#4d6f94',500:'#2a4a6d',600:'#152b43',700:'#0f2033',800:'#0a1624',900:'#070f18',950:'#04090e'},
        indigo: {50:'#fbf1ec',100:'#f5e0d5',200:'#ebc3ae',300:'#dfa17f',400:'#cf8359',500:'#bc6c4a',600:'#a85a3a',700:'#8a4a30',800:'#6e3b27',900:'#55301f',950:'#2e170e'},
      },
      fontFamily: {
        sans: ['"Plus Jakarta Sans"', 'system-ui', 'sans-serif'],
      },
      borderRadius: { '3xl': '1.25rem' },
      fontWeight: { extrabold: '700', black: '700' },
      boxShadow: {
        sm: '0 1px 2px rgb(15 23 42 / 0.03)',
        md: '0 4px 12px rgb(15 23 42 / 0.05)',
        lg: '0 8px 24px rgb(15 23 42 / 0.06)',
        xl: '0 12px 32px rgb(15 23 42 / 0.08)',
      },
    },
  },
  plugins: [],
};
