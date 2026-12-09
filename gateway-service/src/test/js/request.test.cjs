const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const source = fs.readFileSync(path.resolve(__dirname, '../../main/resources/static/index.html'), 'utf8');
const functions = source.slice(source.indexOf('async function request('), source.indexOf('function selectedFilm('));
test('POST displays only the business request and attaches the CSRF token', async () => {
  const calls = [], cards = [];
  const context = {
    performance, exchangeCard: (...args) => {cards.push(args); return {complete() {}, fail() {}};},
    fetch: async (url, options) => {
      calls.push({url, options});
      const body = url === '/bff/csrf' ? {headerName:'X-CSRF-TOKEN', token:'test-token'} : {id:'director-id'};
      return {ok:true, status:200, headers:new Headers(), text:async()=>JSON.stringify(body), json:async()=>body};
    }
  };
  vm.createContext(context); vm.runInContext(functions, context);
  const result = await context.request('/api/directors/idempotent', {method:'POST', csrf:true, body:{name:'Demo'}});
  assert.equal(result.body.id, 'director-id');
  assert.equal(calls.length, 2);
  assert.equal(calls[1].options.headers['X-CSRF-TOKEN'], 'test-token');
  assert.deepEqual(cards.map(card=>card[1]), ['/api/directors/idempotent']);
});
