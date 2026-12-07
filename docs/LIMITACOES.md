# Limitações conhecidas

Este sistema roda em **planos gratuitos**. Eles **não oferecem garantia de disponibilidade empresarial**. Os números abaixo foram conferidos na documentação oficial em 07/12/2026 e podem mudar.

## Servidor (Render free)
- **Suspende após 15 min sem acesso.** Ao ser acessado de novo, leva cerca de 1 min para acordar, segundo o Render. Com Spring Boot em 0,1 CPU, a medição local indica **~46 s só para a aplicação subir**; o valor real no Render será medido na Fase 1.
- **0,1 CPU e 512 MB de RAM.** As primeiras requisições após acordar são lentas (aquecimento).
- **Pode reiniciar a qualquer momento**, e o disco é apagado a cada reinício: nada importante fica no disco do servidor.
- **750 horas por mês** por conta; ao esgotar, o serviço fica suspenso até o mês seguinte.
- **Envio de e-mail por SMTP é bloqueado.**

## Banco (Neon free)
- **1 GB de armazenamento.** Ao atingir o limite, novas gravações falham (as leituras continuam).
- **100 CU-horas por mês.** Ao esgotar, o banco fica suspenso até o mês seguinte, e **o backup também deixa de funcionar** nesse período.
- **Dorme após 5 min sem uso** (não é possível desligar isso no plano gratuito); o primeiro acesso depois disso é mais lento.

## Aplicativo offline
- A **primeira entrada** e a **primeira carga de dados** exigem internet.
- O aplicativo funciona offline, mas **a sincronização depende do servidor** estar acessível.
- **iPhone:** não há sincronização em segundo plano. Os dados são enviados quando o aplicativo está aberto. Instale o PWA na tela inicial: sites não instalados podem ter os dados locais apagados pelo Safari após período sem uso.
- Os dados ainda não sincronizados ficam **somente no aparelho**. Perda, dano, desinstalação ou limpeza dos dados do navegador **pode causar perda** desses registros.

## Backup
- O backup depende de **agendamento externo** (GitHub Actions). Workflows agendados podem ser desativados pelo GitHub após 60 dias sem atividade no repositório.
- Um backup só é considerado válido depois de um **teste de restauração** bem-sucedido.
