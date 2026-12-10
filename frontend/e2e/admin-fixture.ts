import { expect, type APIRequestContext } from '@playwright/test'

function required(name: string): string {
  const value = process.env[name]
  if (!value) throw new Error(`Defina ${name} somente para o ambiente de E2E isolado.`)
  return value
}

// A conta já é criada pelo BootstrapDataRunner, nunca por um cadastro HTTP.
export async function loginAdmin(req: APIRequestContext, api: string) {
  const email = required('QUEUEFLOW_BOOTSTRAP_ADMIN_EMAIL')
  const temporary = required('QUEUEFLOW_BOOTSTRAP_ADMIN_PASSWORD')
  const password = required('E2E_ADMIN_FINAL_PASSWORD')

  let login = await req.post(`${api}/auth/login`, { data: { email, password } })
  if (!login.ok()) {
    login = await req.post(`${api}/auth/login`, { data: { email, password: temporary } })
    expect(login.ok(), 'login do administrador provisionado no servidor').toBeTruthy()
    expect((await login.json()).mustChangePassword).toBe(true)
    const changed = await req.post(`${api}/auth/change-password`, {
      data: { currentPassword: temporary, newPassword: password },
    })
    expect(changed.ok(), 'troca da senha provisória do administrador de E2E').toBeTruthy()
  }
  return { email, password }
}
