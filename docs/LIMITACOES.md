# Limitações conhecidas

Este sistema roda em **planos gratuitos**. Eles **não oferecem garantia de disponibilidade empresarial** (§14). Os limites abaixo foram conferidos na documentação oficial em 07/12/2026 e podem mudar. Os tempos foram **medidos** na Fase 1 ([relatório](fase1-viabilidade.md)).

## Servidor (Render free)
- **Suspende após 15 min sem acesso.** Medido: o primeiro acesso depois disso levou **33,6 s**; os seguintes, ~0,2 s. O Render promete "cerca de 1 minuto", e o aplicativo espera até 90 s antes de considerar falha.
- **0,1 CPU e 512 MB de RAM.** A aplicação usou ~195 MB depois de carga. As primeiras requisições após acordar são mais lentas.
- **Pode reiniciar a qualquer momento**, e o disco é apagado a cada reinício: nada importante fica no disco nem na memória do servidor.
- **750 horas por mês** por conta; ao esgotar, o serviço fica suspenso até o mês seguinte.
- **Envio de e-mail por SMTP é bloqueado.** Por isso, a recuperação de senha usa códigos repassados pelo gestor (D-007).

## Banco (Neon free)
- **1 GB de armazenamento.** Ao atingir o limite, novas gravações falham (as leituras continuam). A estimativa é de menos de 100 MB por ano para 10 caminhões (MODELO-DADOS.md §4).
- **100 CU-horas por mês.** Ao esgotar, o banco fica suspenso até o mês seguinte. Nesse período, o servidor reinicia em ciclo a cada ~3 min (D-005), a sincronização para, e **o backup também deixa de funcionar**. Os aparelhos continuam funcionando offline.
- **Dorme após 5 min sem uso** (não é possível desligar no plano gratuito). Medido: acordar custa **~2,2 s** na primeira consulta.

## Aplicativo offline
- A **primeira entrada** e a **primeira carga de dados** exigem internet. Login, criação de conta, troca de usuário no aparelho e redefinição de senha também.
- O aplicativo funciona offline, mas **a sincronização depende do servidor** estar acessível.
- **Não há sincronização em segundo plano** (em nenhum aparelho): os dados são enviados com o aplicativo aberto.
- **iPhone:** instale o PWA na tela inicial. Sites não instalados podem ter os dados locais apagados pelo Safari após um período sem uso. A permanência do cookie de sessão num PWA instalado no iOS será **verificada em aparelho real** na Fase 9.
- Os dados ainda não sincronizados ficam **somente no aparelho**. Perda, dano, desinstalação ou limpeza dos dados do navegador **causa a perda** desses registros. O aplicativo avisa quando há operações não enviadas há mais de 24 h.
- **Os dados locais não são cifrados pelo aplicativo** (D-016). Quem desbloquear o celular e abrir o aplicativo vê os dados daquele usuário: a frota inteira, no caso do gestor. O bloqueio de tela do celular é a proteção.
- Depois de 30 dias sem conexão, a sessão expira. Os dados e a fila continuam no aparelho, mas só são enviados após um novo login do mesmo usuário.

## Funcionalidades
- **Custo/KM é custo operacional de viagem**: custos fixos sem viagem (seguro, IPVA, salário) não são registrados (D-018).
- **Consumo médio é aproximado** e só aparece quando todos os abastecimentos da viagem têm litros informados.
- Se o **único gestor** perder a senha **e** os códigos de emergência, a recuperação exige um procedimento manual no banco (D-007).

## Backup
- O backup depende de **agendamento externo** (GitHub Actions). Workflows agendados podem ser desativados pelo GitHub após 60 dias sem atividade no repositório.
- Um backup só é considerado válido depois de um **teste de restauração** bem-sucedido.
- **Ainda não configurado em produção** (09/12/2026): faltam as contas e os Secrets do dono (BACKUP.md §2). Até lá, o gestor vê a faixa "ainda não têm cópia de segurança".
- Os dados de `sessoes` e `tentativas_login` não vão no backup (D-039): depois de uma restauração, todos entram de novo com a senha.
- A restauração de verdade é feita num banco **novo e vazio** do Neon, e depois o endereço é trocado no Render (D-040). A ferramenta nunca sobrescreve um banco com dados.
- O backup usa a conexão **direta** do Neon (sem `-pooler`), e cada execução acorda o banco por alguns minutos: menos de 1 CU-hora por mês.
- Se o GitHub desligar o agendamento ou o Actions ficar fora do ar, o aviso só aparece depois de 36 h sem backup.
- Restaurar um backup **invalida o cursor de sincronização** de todos os aparelhos, que então baixam tudo de novo sem perder as operações pendentes. Os aparelhos também **reenviam as operações confirmadas nos últimos 7 dias**, recuperando o que a restauração apagou (SINCRONIZACAO.md §4.4). Alterações feitas **direto no servidor**, sem passar por um aparelho que ainda as guarde (ex.: aparelho formatado depois do envio), se perdem.
