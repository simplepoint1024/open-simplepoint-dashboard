import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {fileURLToPath} from 'node:url';
import {readBackendBundles} from '../../../scripts/i18n/backend-resources.mjs';
import {localizedServerMessage} from './errorMessage.ts';
import {createTranslator} from '../i18n/translator.ts';
const root=new URL('../../../../',import.meta.url);
const bundles=readBackendBundles(fileURLToPath(root));
const domains=[
  ['app.error.','simplepoint-plugins/simplepoint-plugin-app/simplepoint-plugin-app-form-api/src/main/java/org/simplepoint/plugin/app/form/api/error/ApplicationFormErrorCode.java'],
  ['dna.runtime.error.','simplepoint-plugins/simplepoint-plugin-dna/simplepoint-plugin-dna-runtime-api/src/main/java/org/simplepoint/plugin/dna/runtime/api/error/DnaRuntimeErrorCode.java'],
];
for(const locale of ['zh-CN','en-US']) test(`all form and DNA domain errors have actionable ${locale} translations`,()=>{
  const messages=Object.assign({},...Object.values(bundles[locale]??{}));
  const translate=createTranslator(messages);
  for(const [prefix,file] of domains){
    const source=fs.readFileSync(new URL('./'+file,root),'utf8');
    const codes=[...source.matchAll(/^  ([A-Z][A-Z_]+)(?:[,;]|\(Dna|$)/gm)].map(m=>m[1]);
    assert.ok(codes.length>20);
    for(const code of codes){
      const key=prefix+code;
      assert.ok(messages[key],key);
      assert.equal(localizedServerMessage({code,message:'Raw English diagnostic',messageKey:key},translate),messages[key]);
    }
  }
});
