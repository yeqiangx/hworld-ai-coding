// Run tests exclusively against the packaged application and a new in-memory database.
import { spawn } from 'node:child_process'
import { readdirSync, existsSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { join } from 'node:path'

export async function withSampleServer(run) {
  process.chdir(fileURLToPath(new URL('../', import.meta.url)))
  const jar = readdirSync('backend/target').find((name) => /^qixu-.*\.jar$/.test(name))
  if (!jar) throw Error('Run node start.mjs --build-only first')
  const toolDir = '.private/tools'
  const jdk =
    existsSync(toolDir) &&
    readdirSync(toolDir).find(
      (name) => name.startsWith('jdk-21') && existsSync(join(toolDir, name, 'bin')),
    )
  const jvm = spawn(
    jdk ? join(toolDir, jdk, 'bin', 'java') : 'java',
    [
      '-jar',
      join('backend/target', jar),
      '--server.address=127.0.0.1',
      '--server.port=0',
      '--spring.datasource.url=jdbc:h2:mem:journey;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000',
    ],
    { stdio: ['ignore', 'pipe', 'inherit'] },
  )
  let log = ''
  const stop = () => jvm.kill()
  process.once('exit', stop)
  try {
    const base = await new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(Error('Timed out waiting for JVM')), 45000)
      jvm.once('error', (err) => {
        clearTimeout(timer)
        reject(err)
      })
      jvm.on('exit', () => {
        clearTimeout(timer)
        reject(Error('JVM stopped'))
      })
      jvm.stdout.on('data', (data) => {
        log = (log + data).slice(-5000)
        const port = log.match(/Tomcat started on port (\d+)/)?.[1]
        if (port) {
          clearTimeout(timer)
          resolve('http://127.0.0.1:' + port)
        }
      })
    })
    await run(base)
  } catch (error) {
    console.error(log)
    throw error
  } finally {
    stop()
    process.removeListener('exit', stop)
  }
}
