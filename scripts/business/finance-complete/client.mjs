import assert from 'node:assert/strict';

/**
 * Official HTTP session client for SimplePoint standalone/edge endpoints.
 * Reads credentials strictly from caller arguments / environment variables and never logs secrets.
 */
export async function createSession({
  origin = process.env.SIMPLEPOINT_FINANCE_ORIGIN || 'http://127.0.0.1:18089',
  email,
  password,
  tenantId = process.env.SIMPLEPOINT_FINANCE_TENANT_ID || '27063092-5412-49b6-96e2-f6fa89bf82ac',
}) {
  assert(email && password, 'Email and password are required to authenticate via /login');
  const baseUrl = new URL(origin);
  const jar = new Map();
  let csrf = null;
  const tenantHeaders = {};

  async function request(path, {method = 'GET', body, headers = {}, accept = 'application/json'} = {}) {
    const url = new URL(path, baseUrl);
    assert.equal(url.origin, baseUrl.origin, `Request escaped target origin: ${url}`);
    const reqHeaders = {
      Accept: accept,
      ...(jar.size ? {Cookie: [...jar].map(([k, v]) => `${k}=${v}`).join('; ')} : {}),
      ...(csrf ? {'X-CSRF-TOKEN': csrf} : {}),
      ...tenantHeaders,
      ...headers,
    };
    let payload;
    if (body !== undefined) {
      if (body instanceof URLSearchParams) {
        reqHeaders['Content-Type'] = 'application/x-www-form-urlencoded';
        payload = body.toString();
      } else if (typeof body === 'string' || Buffer.isBuffer(body)) {
        reqHeaders['Content-Type'] ??= 'application/x-www-form-urlencoded';
        payload = body;
      } else {
        reqHeaders['Content-Type'] = 'application/json';
        payload = JSON.stringify(body);
      }
    }
    const res = await fetch(url, {
      method,
      headers: reqHeaders,
      body: payload,
      redirect: 'manual',
      signal: AbortSignal.timeout(90_000),
    });
    for (const raw of res.headers.getSetCookie()) {
      const pair = raw.split(';')[0];
      const idx = pair.indexOf('=');
      if (idx > 0) {
        jar.set(pair.slice(0, idx), pair.slice(idx + 1));
      }
    }
    const rawBody = await res.text();
    let parsed;
    try {
      parsed = rawBody ? JSON.parse(rawBody) : undefined;
    } catch {
      parsed = rawBody;
    }
    const data = parsed && typeof parsed === 'object' && Object.hasOwn(parsed, 'data') ? parsed.data : parsed;
    return {
      status: res.status,
      headers: Object.fromEntries(res.headers),
      data,
      parsed,
      raw: rawBody,
      path,
    };
  }

  async function call(path, method = 'GET', body, headers = {}) {
    const reply = await request(path, {method, body, headers});
    assert(
      [200, 201, 204].includes(reply.status),
      `${method} ${path} -> HTTP ${reply.status}: ${reply.raw.slice(0, 600)}`,
    );
    return reply.data;
  }

  // 1. Official Spring Security form login
  const loginPage = await request('/login', {accept: 'text/html'});
  assert.equal(loginPage.status, 200, 'Login page must be reachable');
  const csrfMatch = loginPage.raw.match(/name="_csrf"\s+value="([^"]+)"/);
  assert(csrfMatch?.[1], 'CSRF token missing from /login page');
  const form = new URLSearchParams({
    username: email,
    password,
    _csrf: csrfMatch[1],
    gateway: 'false',
  });
  const signed = await request('/login', {method: 'POST', body: form, accept: 'text/html'});
  assert(
    [302, 303].includes(signed.status) && !signed.headers.location?.includes('error'),
    `Authentication failed for ${email} (status=${signed.status}, location=${signed.headers.location || ''})`,
  );

  // 2. Fetch CSRF token for state-mutating calls
  const csrfPayload = await call('/csrf');
  csrf = csrfPayload?.token;
  assert(csrf, 'Failed to obtain CSRF token after login');

  // 3. Establish organization tenant context
  const tenants = await call('/common/tenants/current');
  const matched = tenants.find((t) => t.tenantId === tenantId);
  assert(
    matched,
    `User ${email} does not have access to tenant ${tenantId}; available: ${tenants.map((t) => t.tenantId).join(', ')}`,
  );
  tenantHeaders['X-Tenant-Id'] = tenantId;
  const authCtx = await call(`/common/tenants/authorization-context-id?tenantId=${encodeURIComponent(tenantId)}`);
  const contextId = typeof authCtx === 'string' ? authCtx : authCtx?.contextId;
  assert(contextId, `Failed to resolve X-Context-Id for ${email} in tenant ${tenantId}`);
  tenantHeaders['X-Context-Id'] = contextId;

  const user = await call('/common/users/current').catch(() => ({email}));

  return {
    email,
    user,
    tenantId,
    contextId,
    origin: baseUrl.origin,
    request,
    call,
  };
}
