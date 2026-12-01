# Simulação acadêmica de filas

Laboratório independente, Java 21, servidor único, atendimento não preemptivo, tempos discretos e dados sintéticos. FIFO, prioridade estrita e cota de normais antes da prioridade. Não representa regras reais do sistema.

```sh
javac -d /tmp/queue-lab QueueSimulation.java SimulationTest.java
java -cp /tmp/queue-lab SimulationTest
java -cp /tmp/queue-lab QueueSimulation
```

Executar dentro de simulation. Cenário de 1000 chegadas, semente 42, carga elevada; resultados não são métricas de produção. Complexidade O(n log n) por ordenação e O(n) memória. Pendente: múltiplas sementes, modelos teóricos, benchmarks e testes adicionais.
