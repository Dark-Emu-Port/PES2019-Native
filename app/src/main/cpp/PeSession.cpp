#include <jni.h>
#include "X64CpuState.h"
#include <cstdint>
#include <vector>
#include <mutex>
#include <sstream>
#include <cstring>
#include <algorithm>
#include <unistd.h>
#include <sys/stat.h>
#include <cerrno>
#include <memory>
#include <stdexcept>
namespace {
using U=uint64_t;
struct Session { std::vector<unsigned char> image; pesx64::CpuState cpu; U preferred=0; };
std::mutex mu;
std::unique_ptr<Session> current;
U rd(const unsigned char* p,int n){ U v=0; for(int i=0;i<n;++i)v|=U(p[i])<<(8*i); return v; }
bool fits(U a,U n,U total){return a<=total && n<=total-a;}
void require(bool ok){if(!ok)throw std::runtime_error("PE invalido");}
void readAt(int fd,U off,unsigned char* dst,U n,U size){
 require(fits(off,n,size));
 while(n){size_t chunk=std::min<U>(n,1024*1024); ssize_t r=pread(fd,dst,chunk,off);
 if(r<0 && errno==EINTR)continue;
 require(r>0); dst+=r;off+=r;n-=r;}
}
std::string report(const Session& s){
 std::ostringstream o; o<<"PES 2019 NATIVE\nSESSAO PE EM MEMORIA\n"
 <<"Imagem: "<<s.image.size()<<" bytes\nBase local: 0x"<<std::hex
 <<reinterpret_cast<uintptr_t>(s.image.data())<<"\nImageBase preferida: 0x"<<s.preferred
 <<"\nRIP virtual convidado: 0x"<<s.cpu.rip
 <<"\nRelocacoes: NAO APLICADAS\nImports: NAO RESOLVIDOS\nExecucao: NAO\n";
 return o.str();
}
std::unique_ptr<Session> load(int fd){
 struct stat st{};require(fd>=0 && fstat(fd,&st)==0 && S_ISREG(st.st_mode) && st.st_size>=64 && U(st.st_size)<=512ULL*1024*1024);
 U size=st.st_size; unsigned char dos[64],coff[24],opt[112];
 readAt(fd,0,dos,64,size);require(dos[0]=='M' && dos[1]=='Z');
 U pe=rd(dos+60,4);readAt(fd,pe,coff,24,size);
 require(!std::memcmp(coff,"PE\0\0",4) && rd(coff+4,2)==0x8664);
 U count=rd(coff+6,2), os=rd(coff+20,2), op=pe+24;
 require(count && count<=96 && os>=112 && fits(op,os,size));
 readAt(fd,op,opt,112,size);require(rd(opt,2)==0x20b);
 U entry=rd(opt+16,4),base=rd(opt+24,8),sz=rd(opt+56,4),headers=rd(opt+60,4);
 require(sz && sz<=384ULL*1024*1024 && headers && headers<=sz && headers<=size && entry<sz && base<=UINT64_MAX-entry);
 U table=op+os;require(fits(table,count*40,headers));
 struct Sec{U r,v,raw,off,flags;};std::vector<Sec> sections;bool executable=false;
 for(U i=0;i<count;++i){
 unsigned char b[40];readAt(fd,table+i*40,b,40,size);
 Sec s{rd(b+12,4),rd(b+8,4),rd(b+16,4),rd(b+20,4),rd(b+36,4)};
 U n=std::max(s.v,s.raw);require(n && s.r>=headers && fits(s.r,n,sz));
 if(s.raw)require(s.off>=headers && fits(s.off,s.raw,size));
 for(auto p:sections)require(s.r>=p.r+std::max(p.v,p.raw) || p.r>=s.r+n);
 if(entry>=s.r && entry-s.r<s.v && (s.flags&0x20000000))executable=true;
 sections.push_back(s);
 }
 require(entry && executable);
 auto s=std::make_unique<Session>();s->image.resize(sz);
 readAt(fd,0,s->image.data(),headers,size);
 for(auto p:sections)if(p.raw)readAt(fd,p.off,s->image.data()+p.r,p.raw,size);
 s->preferred=base;s->cpu.rip=base+entry;return s;
}
}
extern "C" JNIEXPORT jstring JNICALL Java_com_pesnative_PeSession_nativeOpen(JNIEnv* e,jobject,jint fd){
 try{auto s=load(fd);auto msg=report(*s);std::lock_guard<std::mutex> l(mu);current=std::move(s);return e->NewStringUTF(msg.c_str());}
 catch(...){return e->NewStringUTF("ERRO: nao foi possivel carregar a sessao PE. Sessao anterior preservada.");}
}
extern "C" JNIEXPORT jstring JNICALL Java_com_pesnative_PeSession_nativeStatus(JNIEnv* e,jobject){
 try{std::lock_guard<std::mutex> l(mu);auto s=current?report(*current):"Nenhuma sessao ativa.";return e->NewStringUTF(s.c_str());}
 catch(...){return e->NewStringUTF("Erro ao consultar sessao.");}
}
extern "C" JNIEXPORT void JNICALL Java_com_pesnative_PeSession_nativeClose(JNIEnv*,jobject){
 std::lock_guard<std::mutex> l(mu);current.reset();
}
