import {defineConfig} from 'vite'
import vue from '@vitejs/plugin-vue'
import {viteSingleFile} from 'vite-plugin-singlefile'
import solar from '@iconify-json/solar/icons.json' with {type:'json'}

export default defineConfig(({mode})=>{
 const mobile=mode==='android'
 const names='home-smile clock-circle star download scanner folder-up folder-with-files transfer-vertical user-rounded folder file document-text file-spreadsheet presentation-graph file-zip file-code file-video-camera gallery-round music-notes box refresh folder-plus upload add-circle arrow-left grid-2 list magnifer arrow-right settings trash-bin-trash refresh-circle pause play close-circle bell bell-bing chat-round-dots'.split(' ')
 const icons=Object.fromEntries(names.map(n=>[n,solar.icons[n+'-bold-duotone']?.body||solar.icons['file-bold-duotone'].body]))
 return {base:'./',plugins:[vue(),...(mobile?[viteSingleFile()]:[])],define:{__ICONS__:JSON.stringify(icons)},publicDir:mobile?false:'public',build:{target:'es2020',outDir:mobile?'../android/src/main/assets':'dist',emptyOutDir:true}}
})
