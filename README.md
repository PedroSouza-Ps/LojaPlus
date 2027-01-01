# LojaPlus

Loja do servidor, lojas dos jogadores e dinheiro próprio para Minecraft, em menus, no **Java** e no **Bedrock**.

- **Loja do servidor:** mais de 700 itens em 15 categorias, com preços editáveis dentro do jogo.
- **Lojas dos jogadores:** cada um cria a sua, define os preços e vende mesmo offline.
- **Dinheiro próprio:** moeda com o nome que você escolher. Também pode usar o dinheiro de outro plugin, pelo Vault.
- **Banco:** transferências, extrato e poupança com rendimento diário, tudo em um menu.
- **Java e Bedrock:** menus de baú no Java e formulários nativos no Bedrock.
- **Para a equipe:** limite diário de vendas, avisos, histórico, bloqueio de jogadores e vantagens para VIP.

## Requisitos

| | |
|---|---|
| Servidor | Paper, Purpur ou Spigot. Não funciona em Folia |
| Minecraft | Feito para 1.16.4 ou mais novo |
| Obrigatório | Nenhum outro plugin |
| Opcional | [Vault](https://github.com/MilkBowl/Vault), para dividir o dinheiro com outros plugins |
| Opcional | [PlaceholderAPI](https://github.com/PlaceholderAPI/PlaceholderAPI), para mostrar o saldo em placar, tab e chat |
| Opcional | [Geyser e Floodgate](https://geysermc.org), para os formulários do Bedrock |

## Instalação

1. Coloque o `.jar` na pasta `plugins`.
2. Reinicie o servidor. Não use `/reload`.
3. No jogo, digite `/ploja`.

Os dados ficam em `plugins/LojaPlus`. Faça backup das pastas `mercado` (lojas dos jogadores) e `saldos` (dinheiro).

## Dinheiro em outros plugins

Com o Vault instalado, `/pdinheiro modo` escolhe qual dinheiro o servidor usa. Reinicie depois de mudar.

| Modo | O que acontece |
|---|---|
| `proprio` | Todos os plugins que usam Vault passam a usar o dinheiro do LojaPlus |
| `auto` | Usa o dinheiro de outro plugin, se houver; senão, o do LojaPlus |
| `vault` | Usa só o dinheiro de outro plugin |

Para trazer os saldos de outro plugin: `/pimportar dinheiro`, com o LojaPlus no modo `proprio` e o outro plugin ainda ligado.

Com o PlaceholderAPI: `%lojaplus_saldo%`, `%lojaplus_poupanca%` e `%lojaplus_total%`. Com `_numero` no fim, sai só o número.

## Comandos

Todos funcionam juntos (`/ploja`) ou separados (`/p loja`). `<>` é obrigatório e `[]` é opcional; esses sinais não são digitados.

### Jogadores

| Comando | O que faz |
|---|---|
| `/p` | Lista os comandos |
| `/ploja` | Abre o menu principal |
| `/ploja <jogador>` | Abre a loja de um jogador |
| `/ploja servidor [categoria]` | Abre a loja do servidor |
| `/pminhaloja` | Menu para cuidar da própria loja |
| `/pcriarloja` | Cria a sua loja |
| `/padditem <quantidade> <preço>` | Anuncia o item da mão, com preço por unidade |
| `/plistaritem` | Mostra seus anúncios e ids |
| `/preporitem <id> [quantidade]` | Repõe o estoque |
| `/premoveitem <id>` | Remove um anúncio e devolve os itens |
| `/premoverloja confirmar` | Fecha a loja e devolve os itens |
| `/precolher` | Pega itens que a equipe tirou da loja |
| `/pvender [tudo \| mao \| item] [quantidade]` | Vende ao servidor |
| `/pvalorinv` | Mostra quanto vale o inventário |
| `/plimitevenda` | Mostra o limite de venda do dia |
| `/pbanco` | Abre o banco: transferir, poupança, extrato e mais ricos |
| `/psaldo [jogador]` | Mostra o dinheiro |
| `/ppagar <jogador> <valor>` | Envia dinheiro |
| `/ptop` | Mostra os mais ricos |

### Administradores

| Comando | O que faz |
|---|---|
| `/pdinheiro <dar \| tirar \| definir> <jogador> <valor>` | Muda o saldo de um jogador |
| `/pdinheiro nome <singular> <plural>` | Muda o nome da moeda |
| `/pdinheiro inicial <valor>` | Muda o saldo de quem entra pela primeira vez |
| `/pdinheiro formato <texto>` | Muda como o valor aparece, como `$%valor%` |
| `/pdinheiro ver` | Mostra a moeda e a ligação com outros plugins |
| `/pdinheiro modo <auto \| proprio \| vault>` | Escolhe o dinheiro do servidor |
| `/pimportar dinheiro [confirmar]` | Traz os saldos de outro plugin |
| `/pbanco rendimento <porcentagem> [máximo]` | Muda quanto a poupança rende por dia. Com 0, não rende |
| `/peconomia` | Mostra o dinheiro total e a média |
| `/peconomia <dar \| aumentar \| diminuir> <valor> [confirmar]` | Muda o saldo de todos |
| `/plimitevenda <ativar \| desativar>` | Liga ou desliga o limite diário |
| `/plimitevenda definir <valor> [grupo]` | Muda o limite |
| `/peditar additem <categoria> <compra> <venda>` | Adiciona o item da mão |
| `/peditar removeitem <categoria> <item>` | Apaga um item |
| `/peditar preco <categoria> <item> <compra> <venda>` | Muda o preço |
| `/peditar reajustar <categoria ou tudo> <compra, venda ou ambos> <porcentagem>` | Muda vários preços |
| `/peditar <desativar \| ativar> <categoria> [item ou mao]` | Esconde ou mostra um item ou categoria |
| `/peditar desativados` | Lista o que está escondido |
| `/peditar criarsecao <id> [nome]` | Cria uma categoria |
| `/peditar removersecao <id>` | Apaga uma categoria |
| `/pimportar <padrao \| economyshopgui> [confirmar]` | Carrega o catálogo padrão ou converte os arquivos do EconomyShopGUI |
| `/padmin ver <jogador>` | Mostra a loja de um jogador |
| `/padmin removeitem <jogador> <id>` | Tira um anúncio e guarda os itens para o dono |
| `/padmin removerloja <jogador>` | Fecha a loja e guarda os itens para o dono |
| `/padmin <bloquear \| desbloquear> <jogador>` | Impede ou libera a venda |
| `/plojaplus reload` | Recarrega a configuração |

## Permissões

| Permissão | Libera | Padrão |
|---|---|---|
| `lojaplus.mercado.comprar` | `/ploja` | todos |
| `lojaplus.mercado.vender` | Ter a própria loja | todos |
| `lojaplus.mercado.recolher` | `/precolher` | todos |
| `lojaplus.vender` | `/pvender` | todos |
| `lojaplus.valorinv` | `/pvalorinv` | todos |
| `lojaplus.limitevenda` | `/plimitevenda` | todos |
| `lojaplus.dinheiro` | `/pbanco`, `/psaldo`, `/ppagar`, `/ptop` | todos |
| `lojaplus.admin` | Comandos de administrador | OP |
| `lojaplus.alertas` | Avisos de venda alta | OP |
| `lojaplus.desconto.<grupo>` | Desconto na loja do servidor | ninguém |
| `lojaplus.bonus.<grupo>` | Bônus ao vender ao servidor | ninguém |
| `lojaplus.limite.<grupo>` | Limite de venda do grupo | ninguém |
| `lojaplus.limite.ignorar` | Vende sem limite | ninguém |

## Compilar

Precisa do JDK 9 ou mais novo (recomendado: 21) e do Maven:

```
mvn package
```

O `.jar` sai em `target/`. No GitHub, a aba **Actions** compila a cada envio e guarda o `.jar` em *Artifacts*.

## Organização do código

| Arquivo | O que faz |
|---|---|
| `LojaPlus` | Início do plugin e comandos |
| `Settings` | Leitura do `config.yml` |
| `Market`, `PlayerShop` | Regras e dados das lojas dos jogadores |
| `MarketMenus`, `OwnerMenus` | Menus das lojas dos jogadores |
| `ServerShop`, `ServerShopMenus` | Loja do servidor |
| `Bank`, `BankMenus` | Dinheiro próprio, poupança, extrato e menu do banco |
| `AmountMenu` | Tela para escolher um valor |
| `Currency`, `VaultCurrency`, `VaultProvider` | Ligação com o Vault |
| `Placeholders` | Textos do PlaceholderAPI |
| `FormSender`, `BedrockForms` | Formulários do Bedrock |
| `DailyLimit`, `History`, `Items` | Limite diário, histórico e manuseio de itens |
| `ShopImporter` | Conversão dos arquivos do EconomyShopGUI |

## Aviso

LojaPlus é um projeto independente, sem ligação com o EconomyShopGUI, o Vault ou o GeyserMC.
