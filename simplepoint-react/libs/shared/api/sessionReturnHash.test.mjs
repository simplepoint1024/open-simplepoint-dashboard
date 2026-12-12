import assert from 'node:assert/strict';
import {test} from 'node:test';
import {sanitizeReturnHash} from './session.ts';

test('accepts valid internal HashRouter routes and rejects open redirects or auth routes', () => {
  assert.equal(sanitizeReturnHash('#/app/runtime/app1/page1'), '#/app/runtime/app1/page1');
  assert.equal(sanitizeReturnHash('#/workflow/definitions?page=2'), '#/workflow/definitions?page=2');
  assert.equal(sanitizeReturnHash(''), undefined);
  assert.equal(sanitizeReturnHash('#'), undefined);
  assert.equal(sanitizeReturnHash('#/'), undefined);
  assert.equal(sanitizeReturnHash('#//evil.example/phish'), undefined);
  assert.equal(sanitizeReturnHash('https://evil.example/'), undefined);
  assert.equal(sanitizeReturnHash('#/login'), undefined);
  assert.equal(sanitizeReturnHash('#/logout'), undefined);
  assert.equal(sanitizeReturnHash('#/oauth2/authorize'), undefined);
  assert.equal(sanitizeReturnHash('#/app/\r\nLocation: evil'), undefined);
  assert.equal(sanitizeReturnHash('#/' + 'a'.repeat(600)), undefined);
});
