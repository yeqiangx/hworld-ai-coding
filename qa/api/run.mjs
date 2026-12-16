import { spawn } from 'node:child_process'
import { withSampleServer } from '../server.mjs'

await withSampleServer(
  (base) =>
    new Promise((resolve, reject) => {
      const test = spawn(process.execPath, ['--test', 'qa/api/acceptance.test.mjs'], {
        stdio: 'inherit',
        env: { ...process.env, QA_PORT: new URL(base).port, QA_SAMPLE_DB: '1' },
      })
      test.on('error', reject)
      test.on('exit', (status) =>
        status === 0 ? resolve() : reject(Error('HTTP acceptance failed')),
      )
    }),
)
