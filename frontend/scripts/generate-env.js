const fs = require('fs');
const path = require('path');

const frontendRoot = path.resolve(__dirname, '..');
const envPath = path.join(frontendRoot, '.env');
const outputPath = path.join(frontendRoot, 'src', 'assets', 'env.js');
const requiredKeys = [
  'API_BASE_URL',
  'GOOGLE_CLIENT_ID',
  'GOOGLE_IDENTITY_SERVICES_URL',
  'APP_NAME',
  'ENVIRONMENT_NAME',
  'ENABLE_GOOGLE_SIGN_IN'
];
// Optional tenant configuration keys (provide one if the frontend should target a specific tenant):
// TENANT_ID (numeric) or TENANT_CODE (string)
const optionalKeys = ['TENANT_ID', 'TENANT_CODE'];

const cloudBuild = process.env.CLOUD_BUILD === 'true';
if (!fs.existsSync(envPath) && !cloudBuild) {
  throw new Error('Missing frontend/.env. Copy .env.example to .env and provide the runtime configuration.');
}

const values = {};
for (const line of (!cloudBuild && fs.existsSync(envPath) ? fs.readFileSync(envPath, 'utf8') : '').split(/\r?\n/)) {
  const trimmed = line.trim();
  if (!trimmed || trimmed.startsWith('#')) continue;
  const separator = trimmed.indexOf('=');
  if (separator < 1) throw new Error(`Invalid .env entry: ${line}`);
  values[trimmed.slice(0, separator).trim()] = trimmed.slice(separator + 1).trim();
}

// Only explicitly public frontend settings can be embedded in env.js.
if (cloudBuild) {
  Object.assign(values, {
    GOOGLE_CLIENT_ID: '',
    GOOGLE_IDENTITY_SERVICES_URL: 'https://accounts.google.com/gsi/client',
    APP_NAME: 'Stack Portal',
    ENVIRONMENT_NAME: 'cloud',
    ENABLE_GOOGLE_SIGN_IN: 'false'
  });
  for (const key of [...requiredKeys, ...optionalKeys]) {
    if (process.env[key] !== undefined) values[key] = process.env[key];
  }
}

if (cloudBuild) {
  let url;
  try { url = new URL(values.API_BASE_URL); } catch { throw new Error('API_BASE_URL must be an absolute HTTPS URL ending in /api.'); }
  if (url.protocol !== 'https:' || url.username || url.password || url.search || url.hash || url.pathname !== '/api') {
    throw new Error('API_BASE_URL must be an absolute HTTPS URL ending in /api.');
  }
}

for (const key of requiredKeys) {
  if (!(key in values)) throw new Error(`Missing ${key} in ${cloudBuild ? 'cloud build environment' : 'frontend/.env'}.`);
}

const runtimeConfig = {
  apiBaseUrl: values.API_BASE_URL,
  googleClientId: values.GOOGLE_CLIENT_ID,
  googleIdentityServicesUrl: values.GOOGLE_IDENTITY_SERVICES_URL,
  appName: values.APP_NAME,
  environmentName: values.ENVIRONMENT_NAME,
  enableGoogleSignIn: values.ENABLE_GOOGLE_SIGN_IN.toLowerCase() === 'true'
};

// Add optional tenant config if provided.
if (values.TENANT_ID) {
  runtimeConfig.tenantId = Number(values.TENANT_ID);
}
if (values.TENANT_CODE) {
  runtimeConfig.tenantCode = values.TENANT_CODE;
}

fs.writeFileSync(
  outputPath,
  `window.__env = ${JSON.stringify(runtimeConfig, null, 2)};\n`,
  'utf8'
);
