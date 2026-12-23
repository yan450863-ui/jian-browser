const test = require('node:test');
const assert = require('node:assert/strict');
const {targetFor} = require('../../app/src/main/assets/extensions/jian-media-sniffer/navigation.js');
const source = 'https://shop.example/cart';
const route = (href, extra) => targetFor({source, href, ...extra});
test('普通跨站链接的新窗口目标归回当前页，显式关闭规则时不改变', () => {
  assert.equal(route('https://news.example/article', {target: '_blank'}), '_self');
  assert.equal(route('https://news.example/article', {target: '_blank', ordinaryCurrent: false}), null);
  assert.equal(route('https://news.example/article'), null);
});
test('普通跨站 HTTPS 登录注册链接新开标签，原标签不重载', () => {
  for (const path of ['login','signin','register','sign-up','%E7%99%BB%E5%BD%95']) {
    assert.equal(route('https://accounts.example/'+path), '_blank');
  }
  assert.equal(route('/login'), null);
});
test('OAuth/SAML 原生窗口保留，不能把整页重定向强改成窗口', () => {
  const urls = [
    'https://accounts.example/oauth2/authorize?client_id=app&state=secret',
    'https://accounts.example/login?redirect_uri=https%3A%2F%2Fshop.example%2Fcallback',
    'https://accounts.example/sso?SAMLRequest=abc'
  ];
  for (const href of urls) {
    assert.equal(route(href, {target: '_blank'}), null);
    assert.equal(route(href), null);
  }
});
test('命名窗口、iframe、下载及危险方案不改写', () => {
  assert.equal(route('https://accounts.example/login', {target:'loginPopup'}), null);
  assert.equal(route('https://accounts.example/login', {download:true}), null);
  assert.equal(route('https://accounts.example/login', {topLevel:false}), null);
  assert.equal(route('http://accounts.example/login'), null);
  assert.equal(route('https://user@accounts.example/login'), null);
  assert.equal(route('javascript:alert(1)', {target:'_blank'}), null);
});
