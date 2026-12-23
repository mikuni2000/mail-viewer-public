/** @type {import('next').NextConfig} */
const buildTimeJst =
  new Date().toLocaleString('sv-SE', { timeZone: 'Asia/Tokyo' }) + ' JST';

const nextConfig = {
  output: 'export',
  distDir: '../src/main/resources/static',
  trailingSlash: true,
  env: {
    NEXT_PUBLIC_APP_VERSION: process.env.npm_package_version || '0.1.0',
    NEXT_PUBLIC_BUILD_TIME: buildTimeJst,
  },
};

export default nextConfig;
