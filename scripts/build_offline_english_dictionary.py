#!/usr/bin/env python3
"""Generate the pinned US+UK ESDB word list with checksum verification."""
import hashlib,io,pathlib,urllib.request,zipfile
ROOT=pathlib.Path(__file__).resolve().parents[1]; OUT=ROOT/"app/src/main/assets"; VERSION="2026.02.25"
SOURCES=[
("wordlist-en_US-2026.02.25.zip","caeb6ee8a38e98ccbd6e5c717889a1bab68073dcba8a9c0ca6570641926913e9","en_US.txt","README_en_US.txt"),
("wordlist-en_GB-ise-2026.02.25.zip","7ddd492ebb697bd231be0c2df3343d11b9000284db2a0d73760085d9293ff625","en_GB-ise.txt","README_en_GB-ise.txt")]
BASE="https://downloads.sourceforge.net/project/wordlist/speller/"+VERSION+"/"
def get(name,digest):
 req=urllib.request.Request(BASE+name,headers={"User-Agent":"GyanKeyboardDictionaryBuilder/1.0"})
 with urllib.request.urlopen(req,timeout=60) as response: data=response.read()
 actual=hashlib.sha256(data).hexdigest()
 if actual!=digest: raise RuntimeError("SHA-256 mismatch for "+name+": "+actual)
 return data
def main():
 words=set(); notices=[]
 for name,digest,wordfile,readme in SOURCES:
  with zipfile.ZipFile(io.BytesIO(get(name,digest))) as z:
   for line in z.read(wordfile).decode("utf-8").splitlines():
    word="".join(c for c in line.strip().lower() if "a"<=c<="z")
    if 2<=len(word)<=32: words.add(word)
   notices.append("===== "+readme+" =====\n"+z.read(readme).decode("utf-8"))
 OUT.mkdir(parents=True,exist_ok=True)
 (OUT/"english_words_both.txt").write_text("\n".join(sorted(words))+"\n",encoding="utf-8")
 (OUT/"THIRD_PARTY_NOTICES_ESDB.txt").write_text("\n\n".join(notices),encoding="utf-8")
 print("Generated",len(words),"unique US+UK words")
if __name__=="__main__": main()
