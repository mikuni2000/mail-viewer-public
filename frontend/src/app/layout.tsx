import type { Metadata, Viewport } from 'next';
import ServiceWorkerRegistrar from '../components/ServiceWorkerRegistrar';
import './globals.css';

export const metadata: Metadata = {
  title: 'IMAPメールビューア',
  description: 'Next.js & Spring Boot による IMAP メールビューア',
  manifest: '/manifest.webmanifest',
  appleWebApp: {
    capable: true,
    statusBarStyle: 'default',
    title: 'Mail Viewer',
  },
  icons: {
    icon: [
      { url: '/favicon.ico', sizes: 'any' },
      { url: '/icons/icon-192.png', sizes: '192x192', type: 'image/png' },
      { url: '/icons/icon-512.png', sizes: '512x512', type: 'image/png' },
    ],
    apple: [{ url: '/icons/apple-touch-icon.png', sizes: '180x180', type: 'image/png' }],
  },
};

export const viewport: Viewport = {
  width: 'device-width',
  initialScale: 1,
  maximumScale: 5,
  themeColor: [
    { media: '(prefers-color-scheme: light)', color: '#ffffff' },
    { media: '(prefers-color-scheme: dark)', color: '#0f172a' },
  ],
  colorScheme: 'light dark',
};

export default function RootLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  return (
    <html lang="ja">
      <head>
        <script
          dangerouslySetInnerHTML={{
            __html: `(function(){try{var t=localStorage.getItem('mail_viewer_theme');var d=t==='dark'||(!t&&window.matchMedia('(prefers-color-scheme: dark)').matches);if(d){document.documentElement.setAttribute('data-theme','dark');document.documentElement.removeAttribute('data-light-theme');}else{document.documentElement.setAttribute('data-theme','light');var v=t==='light-orange'?'orange':t==='light-gray'?'gray':'blue';document.documentElement.setAttribute('data-light-theme',v);}var f=localStorage.getItem('mail_viewer_font_size')||'medium';document.documentElement.setAttribute('data-font-size',f);}catch(e){}})();`,
          }}
        />
        <script
          dangerouslySetInnerHTML={{
            __html: `(function(){try{var p=window.location.pathname;if(p!=='/'&&p!=='/index.html')return;if(sessionStorage.getItem('mail_viewer_force_pc')==='1')return;var m=/Android|iPhone|iPod|BlackBerry|IEMobile|Opera Mini/i.test(navigator.userAgent)||(navigator.maxTouchPoints>0&&window.innerWidth<=768);if(m){document.documentElement.style.visibility='hidden';window.location.replace('/mobile/'+(window.location.search||''));}}catch(e){}})();`,
          }}
        />
      </head>
      <body>
        <ServiceWorkerRegistrar />
        {children}
      </body>
    </html>
  );
}

