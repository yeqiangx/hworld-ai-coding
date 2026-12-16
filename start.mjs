// Local build & launch, with optional private, project-scoped JDK and Maven installs.
import { existsSync, readdirSync } from 'node:fs'
import { join, delimiter } from 'node:path'
import { fileURLToPath } from 'node:url'
import { spawnSync } from 'node:child_process'

process.chdir(fileURLToPath(new URL('.', import.meta.url)))
const win = process.platform === 'win32'
const tools = '.private/tools'
if (existsSync(tools)) {
  const dirs = readdirSync(tools)
  for (const prefix of ['jdk-21', 'apache-maven-3']) {
    const dir = dirs.find((name) => name.startsWith(prefix) && existsSync(join(tools, name, 'bin')))
    if (!dir) continue
    const home = join(process.cwd(), tools, dir)
    if (prefix === 'jdk-21') process.env.JAVA_HOME = home
    process.env.PATH = join(home, 'bin') + delimiter + process.env.PATH
  }
}
function run(command, args, cwd = '.') {
  const result = spawnSync(command, args, {
    cwd,
    stdio: 'inherit',
    shell: win && command !== 'java',
  })
  if (result.error || result.status !== 0) {
    if (result.error) console.error(result.error.message)
    console.error('请检查 Node.js 20+、JDK 21、Maven 3.9+ 及依赖下载情况。')
    process.exit(result.status || 1)
  }
}
if (!process.argv.includes('--skip-build')) {
  run('npm', ['ci', '--no-audit', '--no-fund'], 'frontend')
  run('npm', ['run', 'build'], 'frontend')
  run('mvn', ['-B', '-ntp', 'clean', 'package'], 'backend')
}
if (!process.argv.includes('--build-only')) {
  const jar = readdirSync('backend/target').find((f) => /^qixu-.*\.jar$/.test(f))
  if (!jar) throw Error('请先运行 node start.mjs --build-only')
  const options = process.argv.includes('--fresh')
    ? ['--spring.datasource.url=jdbc:h2:mem:qixu;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000']
    : []
  run('java', ['-jar', join('backend', 'target', jar), ...options])
}
