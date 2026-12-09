/**
 * Notificações Web Push (etapa 10.7, D-056): o motorista é avisado de uma viagem nova; o gestor, de viagem iniciada
 * ou finalizada. Ouve os eventos do módulo de viagens na mesma transação, grava a notificação numa fila (tabela
 * {@code notificacoes}) e um envio periódico a entrega. Lê viagens, caminhões e usuários só por SQL, para montar o
 * texto, como o módulo de relatórios; não altera tabela de outro módulo. Nenhum valor financeiro sai daqui.
 */
package br.com.gestaofrota.notificacoes;
