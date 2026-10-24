import fs from 'node:fs';
import vm from 'node:vm';
import assert from 'node:assert/strict';
import ts from 'typescript';
import { parse, compileTemplate } from '@vue/compiler-sfc';

const source = fs.readFileSync(new URL('../src/App.vue', import.meta.url), 'utf8');
const { descriptor, errors } = parse(source);
assert.deepEqual(errors, []);
assert.deepEqual(compileTemplate({ source: descriptor.template.content, filename: 'App.vue', id: 'auth-regression' }).errors, []);
const script = descriptor.scriptSetup.content.replace(/^import .*$/gm, '');
const compiled = ts.transpileModule(`${script}
globalThis.app = { submitAuth, loadPrivate, switchLoginRole, openRegistration, logout, openPrivate, loginRole, registerMode, credentials, user, token, page, loginOpen, error, pets };`, {
  compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.None },
}).outputText;

function setup(initial = {}) {
  const calls = [], messages = [], storage = new Map(Object.entries(initial));
  let activeToken = '', mounted, replyRole;
  class ApiError extends Error {
    constructor(message, status = 500, code = 'UNKNOWN') { super(message); this.status = status; this.code = code; }
  }
  const api = new Proxy({}, { get(_, name) { return async (...args) => {
    calls.push({ name, args, token: activeToken });
    if (name === 'login' || name === 'merchantLogin') {
      const role = args[0] === 'owner' ? 'MERCHANT' : 'USER';
      if (role !== (name === 'merchantLogin' ? 'MERCHANT' : 'USER')) throw new ApiError('请使用对应登录入口', 403, 'LOGIN_ROLE_MISMATCH');
      return { accessToken: role, account: { role: replyRole || role } };
    }
    if (name === 'profile') return { id: '1', nickname: activeToken, role: activeToken };
    if (name === 'shop') return { operationStatus: 'OPEN' };
    if (name === 'pets') return [{ id: 'pet1', nickname: '豆包' }];
    return { items: [] };
  }; }});
  const context = vm.createContext({
    api, ApiError, newKey: () => 'key', setAccessToken: token => { activeToken = token; },
    ref: value => ({ value }), computed: getter => ({ get value() { return getter(); } }),
    onMounted: callback => { mounted = callback; }, onUnmounted: () => {}, shanghaiDate: () => '2026-10-24', displayTime: value => value,
    document: {visibilityState:'visible', addEventListener(){},removeEventListener(){}}, window: {addEventListener(){},removeEventListener(){}},
    ElMessage: message => messages.push(message),
    localStorage: { getItem: key => storage.get(key), setItem: (key, value) => storage.set(key, value), removeItem: key => storage.delete(key) },
    console, Date, Intl,
  });
  vm.runInContext(compiled, context);
  return { app: context.app, calls, messages, storage, mount: () => mounted(), setReplyRole: role => { replyRole = role; } };
}
const login = async (test, name) => { test.app.credentials.value = { username: name, password: 'TestPassword123!', nickname: '顾客' }; await test.app.submitAuth(); };
const names = test => test.calls.map(call => call.name);

const legacy = setup({ petlife_token: 'MERCHANT', petlife_merchant_token: 'MERCHANT' });
await legacy.mount();
assert.equal(legacy.app.loginRole.value, 'USER');
assert.equal(legacy.app.page.value, 'home');
assert.equal(legacy.app.loginOpen.value, true);
assert.equal(names(legacy).includes('merchantOrders'), false);
assert.equal(legacy.storage.has('petlife_token'), false);
await legacy.app.switchLoginRole('MERCHANT');
assert.equal(legacy.app.loginOpen.value, true, 'Selecting merchant must show the credential form');
assert.equal(legacy.app.token.value, '');
await login(legacy, 'owner');
assert.equal(legacy.app.user.value.role, 'MERCHANT');
assert.equal(legacy.app.page.value, 'merchant');
assert.equal(legacy.storage.get('petlife_merchant_token'), 'MERCHANT');
assert.equal(names(legacy).some(name => ['pets', 'orders', 'coupons'].includes(name)), false);
await legacy.app.openPrivate('profile');
assert.equal(legacy.app.page.value, 'merchant');
await legacy.app.switchLoginRole('USER');
assert.equal(legacy.app.user.value, null);
assert.equal(legacy.app.credentials.value.password, '');
assert.equal(legacy.app.page.value, 'home');
await login(legacy, 'customer');
assert.equal(legacy.app.page.value, 'home');
assert.equal(legacy.app.user.value.role, 'USER');
assert.equal(legacy.storage.get('petlife_user_token'), 'USER');
assert.ok(names(legacy).includes('pets'));
assert.equal(legacy.app.pets.value[0].id, 'pet1');
legacy.app.logout();
assert.equal(legacy.storage.has('petlife_user_token'), false);
assert.equal(legacy.app.loginRole.value, 'USER');
assert.equal(legacy.app.user.value, null);

const restored = setup({ petlife_user_token: 'USER', petlife_merchant_token: 'MERCHANT' });
await restored.mount();
assert.equal(restored.app.user.value.role, 'USER');
assert.equal(restored.app.page.value, 'home');
assert.equal(names(restored).includes('merchantOrders'), false);

const wrong = setup();
await login(wrong, 'owner');
assert.equal(wrong.app.token.value, '');
assert.equal(wrong.app.loginOpen.value, true);
assert.ok(wrong.app.error.value);
await wrong.app.switchLoginRole('MERCHANT');
await login(wrong, 'customer');
assert.equal(wrong.app.token.value, '');
assert.equal(wrong.app.page.value, 'home');

const register = setup();
register.app.openRegistration();
await login(register, 'new_customer');
assert.deepEqual(names(register), ['register']);
assert.equal(register.app.registerMode.value, false);
assert.equal(register.app.token.value, '');
assert.equal(register.app.credentials.value.password, '');
await register.app.switchLoginRole('MERCHANT');
assert.equal(register.app.registerMode.value, false);

const mismatch = setup();
mismatch.setReplyRole('MERCHANT');
await login(mismatch, 'customer');
assert.equal(mismatch.app.token.value, '');
assert.equal(mismatch.storage.has('petlife_user_token'), false);

// Exercise the real API client: authentication requests and data requests use different headers.
const apiSource = fs.readFileSync(new URL('../src/lib/api.ts', import.meta.url), 'utf8')
  .replace(/export /g, '').replace('import.meta.env.VITE_API_ROOT', "''");
const requests = [];
const client = vm.createContext({ Headers, FormData, fetch: async (url, init) => { requests.push({ url, headers: init.headers }); return { ok: true, status: 200, text: async () => '{"code":"OK","data":{}}' }; } });
vm.runInContext(ts.transpileModule(`${apiSource}\nglobalThis.client = { api, setAccessToken };`, { compilerOptions: { target: ts.ScriptTarget.ES2020 } }).outputText, client);
client.client.setAccessToken('merchant-session');
await client.client.api.login('customer', 'password');
await client.client.api.merchantLogin('owner', 'password');
await client.client.api.profile();
assert.equal(requests[0].headers.has('Authorization'), false);
assert.equal(requests[1].headers.has('Authorization'), false);
assert.equal(requests[2].headers.get('Authorization'), 'Bearer merchant-session');
console.log('PASS: customer registration/login, merchant entrance, role rejection, session isolation, navigation, logout, pet refresh, and API authentication headers');
