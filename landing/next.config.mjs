/** @type {import('next').NextConfig} */
const nextConfig = {
  reactStrictMode: true,
  // A landing é publicada como estáticos pelo nginx (/var/www/osmech.com.br).
  // Sem `output: "export"` o build gera .next/ (servidor Node) e o deploy
  // que copia `out/` falhava silenciosamente.
  output: "export",
  // Gera /pagina/index.html — funciona no nginx sem try_files por rota.
  trailingSlash: true,
  // next/image não pode usar o otimizador em export estático.
  images: {
    unoptimized: true,
  },
  // Headers de segurança (CSP/HSTS etc.) são aplicados pelo nginx
  // (nginx/security-headers-landing.conf); `headers()` é incompatível com export.
};

export default nextConfig;
