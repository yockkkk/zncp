import { pathToFileURL } from 'node:url'
import path from 'node:path'
import fs from 'node:fs'

export async function resolve(specifier, context, nextResolve) {
  if (specifier.includes('api/client')) {
    return {
      url: 'data:text/javascript,export const API_BASE = "/api"; export default {};',
      format: 'module',
      shortCircuit: true
    }
  }
  if (specifier.startsWith('./') || specifier.startsWith('../')) {
    const parentURL = context.parentURL ? new URL(context.parentURL) : null
    if (parentURL && parentURL.protocol === 'file:') {
      const parentDir = path.dirname(parentURL.pathname.replace(/^\/([a-zA-Z]:)/, '$1'))
      const resolvedPath = path.resolve(parentDir, specifier)
      if (fs.existsSync(resolvedPath + '.js')) {
        return {
          url: pathToFileURL(resolvedPath + '.js').href,
          format: 'module',
          shortCircuit: true
        }
      }
    }
  }
  return nextResolve(specifier, context)
}
