package br.com.timachado.vasos

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun GroupAccessDialog(sessionProvider:suspend ()->CloudSession,onDismiss:()->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var people by remember{mutableStateOf<List<GroupMember>>(emptyList())}
    var invite by remember{mutableStateOf<String?>(null)}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    var revoke by remember{mutableStateOf<GroupMember?>(null)}
    var cancelAll by remember{mutableStateOf(false)}
    var legacyAccess by remember{mutableStateOf(false)}
    fun action(block:suspend (CloudSession)->Unit){
        if(busy)return
        busy=true
        message=""
        scope.launch {
            try {block(sessionProvider())}
            catch(e:CancellationException){throw e}
            catch(e:Exception){message=e.message?:"Não foi possível concluir. Tente novamente."}
            finally{busy=false}
        }
    }
    LaunchedEffect(Unit){action{people=Cloud.members(it)}}
    revoke?.let{person->
        AlertDialog(onDismissRequest={if(!busy)revoke=null},title={Text("Remover acesso?")},
            text={Text("O integrante "+person.login+" perderá acesso ao catálogo ao sincronizar novamente.")},
            confirmButton={TextButton(enabled=!busy,onClick={
                revoke=null
                action{
                    if(Cloud.revokeMember(it,person.id)){people=people.filter{p->p.id!=person.id};message="Acesso removido"}
                    else {people=Cloud.members(it);message="Este acesso já foi removido"}
                }
            }){Text("Remover")}},dismissButton={TextButton(enabled=!busy,onClick={revoke=null}){Text("Cancelar")}})
    }
    if(cancelAll)AlertDialog(onDismissRequest={if(!busy)cancelAll=false},
        title={Text("Cancelar convites pendentes?")},
        text={Text("Todos os convites ainda não usados deixarão de funcionar. Os integrantes já cadastrados continuarão com acesso.")},
        confirmButton={TextButton(enabled=!busy,onClick={cancelAll=false;action{val n=Cloud.cancelInvites(it);invite=null;message="${n} convite(s) cancelado(s)"}}){Text("Cancelar convites")}},
        dismissButton={TextButton(enabled=!busy,onClick={cancelAll=false}){Text("Voltar")}})
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text("Acessos do grupo")},text={
        Column(Modifier.heightIn(max=470.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("Novos integrantes entram diretamente com o Google. Gerencie as permissões do grupo aqui.",style=MaterialTheme.typography.bodyMedium)
            TextButton(enabled=!busy,onClick={legacyAccess=!legacyAccess}){Text(if(legacyAccess)"Ocultar opções de acesso antigo" else "Opções de acesso antigo")}
            if(legacyAccess){
            Text("Convites opcionais para contas antigas sem Google.",style=MaterialTheme.typography.bodySmall)
            Button(enabled=!busy,onClick={action{invite=Cloud.newInvite(it);message="Convite gerado"}},modifier=Modifier.fillMaxWidth()){
                Text("Gerar convite")
            }
            invite?.let{raw->
                val formatted=raw.chunked(8).joinToString("-")
                Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=MaterialTheme.shapes.large,modifier=Modifier.fillMaxWidth()){
                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(formatted,fontWeight=FontWeight.SemiBold)
                        FilledTonalButton(onClick={
                            val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Convite Vasos de Bênção",formatted))
                            message="Convite copiado"
                        },modifier=Modifier.fillMaxWidth()){Text("Copiar código")}
                        FilledTonalButton(onClick={
                            val text="Convite individual • Vasos de Bênção\nAbra o aplicativo, toque em Perfil e configurações, Acessar conta antiga e escolha Tenho convite.\nCódigo: "+formatted+"\nVálido por 7 dias e para um único cadastro."
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,text)},"Compartilhar convite"))
                        },modifier=Modifier.fillMaxWidth()){Text("Compartilhar convite")}
                    }
                }
            }
            TextButton(enabled=!busy,onClick={cancelAll=true}){Text("Cancelar convites pendentes")}
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Text("Integrantes",style=MaterialTheme.typography.titleMedium)
                TextButton(enabled=!busy,onClick={action{people=Cloud.members(it);message="Lista atualizada"}}){Text("Atualizar")}
            }
            if(busy) LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
            if(people.isEmpty()&&!busy)Text("Nenhum acesso encontrado.",style=MaterialTheme.typography.bodySmall)
            people.forEach{person->
                Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth()){
                    Column(Modifier.padding(12.dp)){
                        Text(person.login,fontWeight=FontWeight.SemiBold)
                        Text(if(person.role=="leader")"Líder" else "Integrante",style=MaterialTheme.typography.bodySmall)
                        if(person.role=="member")TextButton(enabled=!busy,onClick={revoke=person}){Text("Remover acesso",color=MaterialTheme.colorScheme.error)}
                    }
                }
            }
            if(message.isNotBlank())Text(message,style=MaterialTheme.typography.bodyMedium)
        }
    },confirmButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Fechar")}})
}


