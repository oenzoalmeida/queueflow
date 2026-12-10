# Testes E2E em navegador real

O diretório `frontend/e2e` contém specs [Playwright](https://playwright.dev) que
sobem o fluxo crítico inteiro em Chromium de verdade: emissão no totem, chamada
pelo atendente e atualização do display público via WebSocket (sem reload).

## Rodando localmente

1. PostgreSQL em `localhost:5433` com banco **vazio** `queueflow_test`
   (usuário/senha `queueflow`, mesmo do perfil `test`). Use apenas uma base local descartável:
   ```bash
   dropdb -p 5433 -U queueflow queueflow_test 2>/dev/null
   createdb -p 5433 -U queueflow queueflow_test
   ```
2. Na shell da sessão de E2E, gere credenciais exclusivas e suba o backend com provisionamento interno. Mantenha as variáveis exportadas para o passo Playwright na mesma shell:
   ```bash
   export JWT_SECRET="$(openssl rand -base64 48)"
   export QUEUEFLOW_BOOTSTRAP_ADMIN_EMAIL=admin-e2e@test.io
   export QUEUEFLOW_BOOTSTRAP_ADMIN_PASSWORD="$(openssl rand -hex 16)"
   export QUEUEFLOW_BOOTSTRAP_ATTENDANT_EMAIL=bootstrap-attendant-e2e@test.io
   export QUEUEFLOW_BOOTSTRAP_ATTENDANT_PASSWORD="$(openssl rand -hex 16)"
   export E2E_ADMIN_FINAL_PASSWORD="$(openssl rand -hex 16)"
   (cd backend && ./mvnw -DskipTests package)
   SPRING_PROFILES_ACTIVE=test QUEUEFLOW_BOOTSTRAP_ENABLED=true \
     SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5433/queueflow_test \
     java -jar backend/target/*.jar &
   ```
3. Frontend (build de produção servido em :5173, porta liberada no CORS do perfil test):
   ```bash
   cd frontend && npm ci
   VITE_API_URL=http://localhost:8080 VITE_WS_URL=http://localhost:8080 npm run build
   npx vite preview --port 5173 --strictPort &
   ```
4. Specs:
   ```bash
   npx playwright install chromium   # primeira vez
   npm run test:e2e                  # fluxo crítico + capturas para docs/screenshots
   ```

Na CI o job `e2e` executa os mesmos passos (sem gravar as capturas no repositório).
As imagens em `docs/screenshots/` são capturas reais deste ambiente.
