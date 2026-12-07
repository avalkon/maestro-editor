"""Render the versioned Markdown user manual as the PDF bundled in Composer.

Run: python -m pip install reportlab
     python tools/generate-manual.py
The chapter layout is intentionally deterministic, with a checked page budget.
"""
from pathlib import Path
import html
import re
import xml.etree.ElementTree as ET

from reportlab.lib import colors
from reportlab.lib.pagesizes import letter
from reportlab.lib.styles import ParagraphStyle
from reportlab.pdfgen import canvas
from reportlab.platypus import Paragraph, Table, TableStyle
from reportlab.lib.utils import ImageReader

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "docs/Composer-User-Manual.md"
OUTPUT = ROOT / "studio-resources/docs/Composer-User-Manual.pdf"
W, H = letter
M = 47
WIDTH = W - 2*M
NAVY = colors.HexColor("#182b3b")
INK = colors.HexColor("#1d3242")
MUTED = colors.HexColor("#536a76")
TEAL = colors.HexColor("#167c73")
MINT = colors.HexColor("#73d9c1")
GOLD = colors.HexColor("#ffc578")
LINE = colors.HexColor("#d4e1e5")
PALE = colors.HexColor("#eef5f6")
WHITE = colors.white

BODY = ParagraphStyle("manual-body", fontName="Helvetica", fontSize=11.3, leading=15.5,
                      textColor=INK, spaceAfter=6)
SMALL = ParagraphStyle("manual-small", parent=BODY, fontSize=9.2, leading=12,
                       textColor=MUTED)
HEAD = ParagraphStyle("manual-head", fontName="Helvetica-Bold", fontSize=13.2,
                      leading=16, textColor=TEAL)
TABLE_BODY = ParagraphStyle("manual-table", parent=BODY, fontSize=10.5, leading=13.5)
TABLE_HEAD = ParagraphStyle("manual-table-head", parent=TABLE_BODY,
                            fontName="Helvetica-Bold", textColor=WHITE)
BULLET = ParagraphStyle("manual-bullet", parent=BODY, leftIndent=15,
                        firstLineIndent=0, bulletIndent=2, spaceAfter=4)
NUMBER = ParagraphStyle("manual-number", parent=BULLET, leftIndent=22)

def rich(text):
    """Small, deliberately limited Markdown subset; escape raw HTML first."""
    text=html.escape(text.strip(), quote=False)
    text=re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", text)
    text=re.sub(r"`([^`]+)`", r'<font name="Courier">\1</font>', text)
    return text

def paragraph(c, text, y, style=BODY, x=M, width=WIDTH, gap=6, bullet=None):
    p=Paragraph(rich(text), style, bulletText=bullet)
    _, h=p.wrap(width, H)
    if y-h < 43:
        raise ValueError(f"Page overflow at: {text[:90]} (y={y:.1f}, height={h:.1f})")
    p.drawOn(c, x, y-h)
    return y-h-gap

def table(c, rows, y):
    if len(rows)<2 or any(len(row)!=len(rows[0]) for row in rows):
        raise ValueError("Invalid Markdown table")
    data=[[Paragraph(rich(cell), TABLE_HEAD if i==0 else TABLE_BODY)
           for cell in row] for i,row in enumerate(rows)]
    fractions=[.34,.66] if len(rows[0])==2 else [1/len(rows[0])]*len(rows[0])
    obj=Table(data, colWidths=[WIDTH*f for f in fractions], hAlign="LEFT")
    obj.setStyle(TableStyle([
        ("BACKGROUND",(0,0),(-1,0),NAVY),
        ("ROWBACKGROUNDS",(0,1),(-1,-1),[WHITE,PALE]),
        ("VALIGN",(0,0),(-1,-1),"TOP"),
        ("LINEBELOW",(0,0),(-1,0),.6,TEAL),
        ("LINEBELOW",(0,1),(-1,-1),.35,LINE),
        ("LEFTPADDING",(0,0),(-1,-1),8),
        ("RIGHTPADDING",(0,0),(-1,-1),8),
        ("TOPPADDING",(0,0),(-1,-1),5),
        ("BOTTOMPADDING",(0,0),(-1,-1),5),
    ]))
    _,h=obj.wrap(WIDTH,H)
    if y-h<43: raise ValueError(f"Table overflow (y={y:.1f}, height={h:.1f})")
    obj.drawOn(c,M,y-h)
    return y-h-9

def text_color(c,color,font,size,x,y,text):
    c.setFillColor(color); c.setFont(font,size); c.drawString(x,y,text)

def workspace(c,y):
    """Schematic, not a screenshot; elements correspond to named UI areas."""
    h=166; x=M; bot=y-h
    c.setFillColor(NAVY); c.roundRect(x,bot,WIDTH,h,7,fill=1,stroke=0)
    c.setFillColor(colors.HexColor("#38566c"));c.roundRect(x+8,y-24,WIDTH-16,16,3,fill=1,stroke=0)
    text_color(c,WHITE,"Helvetica-Bold",8,x+15,y-19,"PROJECT     EDIT     COMPOSE     CLIPS     TRACKS     WORKSPACE     TRANSPORT     HELP")
    sx=x+10; sy=bot+10; sw=112; sh=h-39
    c.setFillColor(colors.HexColor("#2c4456"));c.roundRect(sx,sy,sw,sh,4,fill=1,stroke=0)
    text_color(c,MINT,"Helvetica-Bold",9,sx+9,y-42,"SIDEBAR")
    for i,t in enumerate(["Stats","Song Info","LOTRO"]):text_color(c,WHITE,"Helvetica",9,sx+9,y-57-13*i,t)
    xx=sx+sw+8; ww=WIDTH-sw-29
    for b,ph,label in [(y-75,45,"TRACKS / ARRANGEMENT"),(y-119,39,"PIANO ROLL"),(bot+10,31,"MIXER CONSOLE")]:
        c.setFillColor(colors.HexColor("#2c4456"));c.roundRect(xx,b,ww,ph,4,fill=1,stroke=0)
        text_color(c,MINT,"Helvetica-Bold",8,xx+8,b+ph-11,label)
        c.setFillColor(TEAL)
        if label.startswith("TRACKS"):
            for dx,dy,w in [(9,8,65),(83,8,44),(32,20,55),(151,20,89),(188,8,70)]:
                c.roundRect(xx+dx,b+dy,w,7,2,fill=1,stroke=0)
        elif label.startswith("PIANO"):
            for dx,dy,w in [(22,7,36),(64,13,40),(105,6,38),(153,17,45),(215,10,49)]:
                c.roundRect(xx+dx,b+dy,w,5,2,fill=1,stroke=0)
        else:
            for i in range(10):
                c.setStrokeColor(LINE);c.line(xx+10+i*27,b+4,xx+10+i*27,b+16)
                c.setFillColor(MINT);c.rect(xx+6+i*27,b+5+(i%3)*3,8,4,fill=1,stroke=0)
    return paragraph(c,"Workspace schematic; pane sizes and order can be changed.",bot-5,SMALL,gap=6)

def faders(c,y):
    h=66
    for i,(label,col,description) in enumerate([("LEVEL",NAVY,"Mixer gain"),("REL",TEAL,"Written velocities")]):
        x=M+i*(WIDTH/2+4); w=WIDTH/2-4
        c.setFillColor(PALE); c.roundRect(x,y-h,w,h,6,fill=1,stroke=0)
        c.setFillColor(col);c.roundRect(x+9,y-26,65,18,4,fill=1,stroke=0)
        text_color(c,WHITE,"Helvetica-Bold",9,x+18,y-20,label)
        text_color(c,INK,"Helvetica-Bold",13,x+84,y-21,description)
        c.setStrokeColor(MUTED);c.line(x+20,y-50,x+w-20,y-50)
        c.setFillColor(col);c.roundRect(x+w*.6,y-56,15,12,2,fill=1,stroke=0)
    return y-h-9

def callout(c,text,y):
    p=Paragraph(rich(text),BODY); _,h=p.wrap(WIDTH-24,H)
    if y-h-15<43:raise ValueError("Callout overflow")
    c.setFillColor(PALE);c.roundRect(M,y-h-16,WIDTH,h+16,6,fill=1,stroke=0)
    c.setFillColor(TEAL);c.roundRect(M,y-h-16,4,h+16,2,fill=1,stroke=0)
    p.drawOn(c,M+12,y-h-8)
    return y-h-24

def render_body(c,lines,y):
    i=0
    while i<len(lines):
        line=lines[i].strip()
        if not line: i+=1;continue
        if line.startswith("### "):
            y-=5;y=paragraph(c,line[4:],y,HEAD,gap=6);i+=1
        elif line.startswith("<!-- diagram: "):
            y={"workspace":workspace,"faders":faders}[line.split()[2]](c,y);i+=1
        elif line.startswith("> "):
            y=callout(c,line[2:],y);i+=1
        elif line.startswith("|"):
            rows=[]
            while i<len(lines) and lines[i].strip().startswith("|"):
                cells=[cell.strip() for cell in lines[i].strip().strip("|").split("|")]
                if not all(re.fullmatch(r"[:\- ]+",cell) for cell in cells): rows.append(cells)
                i+=1
            y=table(c,rows,y)
        elif line.startswith("- ") or re.match(r"^\d+\. ",line):
            match=re.match(r"^(\d+)\. (.*)",line)
            if match:
                y=paragraph(c,match.group(2),y,NUMBER,gap=4,bullet=match.group(1)+".")
            else:
                y=paragraph(c,line[2:],y,BULLET,gap=4,bullet="•")
            i+=1
        else:
            words=[line];i+=1
            while i<len(lines) and lines[i].strip() and not re.match(r"^(### |<!-- diagram: |> |\||- |\d+\. )",lines[i].strip()):
                words.append(lines[i].strip());i+=1
            y=paragraph(c," ".join(words),y)
    return y

def chrome(c,chapter,title,page,total,version):
    c.setFillColor(NAVY);c.rect(0,H-98,W,98,fill=1,stroke=0)
    text_color(c,MINT,"Helvetica-Bold",9,M,H-27,f"COMPOSER   /   USER MANUAL   /   {version}")
    text_color(c,GOLD,"Helvetica-Bold",11,M,H-50,chapter)
    text_color(c,WHITE,"Helvetica-Bold",23,M,H-77,title)
    c.setStrokeColor(LINE);c.line(M,38,W-M,38)
    text_color(c,MUTED,"Helvetica",8.5,M,25,"Composer  •  Sinduriel of Sting")
    c.setFillColor(MUTED);c.setFont("Helvetica",8.5);c.drawRightString(W-M,25,f"{page} / {total}")
    return H-117

def main():
    source=SOURCE.read_text(encoding="utf-8")
    version=ET.parse(ROOT/"pom.xml").getroot().find("{http://maven.apache.org/POM/4.0.0}version").text
    if f"Composer {version} |" not in source:raise ValueError("Manual and POM versions differ")
    sections=re.split(r"^## (\d\d) \| (.+)$",source,flags=re.M)
    chapters=[(sections[i],sections[i+1],sections[i+2].splitlines()) for i in range(1,len(sections),3)]
    if [x[0] for x in chapters]!=[f"{i:02d}" for i in range(1,len(chapters)+1)]:
        raise ValueError("Chapters must be numbered consecutively")
    total=len(chapters)+2
    OUTPUT.parent.mkdir(parents=True,exist_ok=True)
    c=canvas.Canvas(str(OUTPUT),pagesize=letter,invariant=1,pageCompression=1)
    c.setTitle(f"Composer {version} - User Manual");c.setAuthor("Sinduriel of Sting")
    c.setSubject("Installation, composition, LOTRO export, MIDI and troubleshooting")
    c.bookmarkPage("cover");c.addOutlineEntry("Cover","cover",0)
    c.setFillColor(NAVY);c.rect(0,0,W,H,fill=1,stroke=0)
    c.setFillColor(colors.HexColor("#27465c"));c.circle(W-33,H-35,170,fill=1,stroke=0)
    c.drawImage(ImageReader(str(ROOT/"packaging/icons/composer.png")),M,H-169,92,92,mask="auto")
    text_color(c,MINT,"Helvetica-Bold",12,M,H-215,"COMPOSITION  /  ARRANGEMENT  /  LOTRO")
    text_color(c,WHITE,"Helvetica-Bold",45,M,H-278,"Composer")
    text_color(c,WHITE,"Helvetica",35,M,H-322,"User Manual")
    text_color(c,GOLD,"Helvetica-Bold",16,M,H-356,f"Version {version}  |  Release candidate")
    cover=ParagraphStyle("cover",fontName="Helvetica",fontSize=15,leading=22,textColor=colors.HexColor("#e5f0f3"))
    paragraph(c,"Create, edit and arrange music, connect MIDI controllers and prepare compositions for The Lord of the Rings Online.",H-389,cover,width=WIDTH-32)
    for i,(label,detail) in enumerate([("START","Installation and first composition"),("CREATE","Notes, clips, timing, musical tools and mixing"),("PERFORM","Recording, control surfaces and LOTRO export"),("PROTECT","Save, recover and troubleshoot")]):
        yy=257-i*42
        text_color(c,MINT,"Helvetica-Bold",10,M,yy,label)
        text_color(c,WHITE,"Helvetica",12,M+93,yy,detail)
        c.setStrokeColor(colors.HexColor("#38566c"));c.line(M,yy-13,W-M,yy-13)
    text_color(c, colors.HexColor("#afc8d2"),"Helvetica",10,M,45,"Developed by Sinduriel of Sting • Based on the retained Maestro engine")
    c.showPage()
    c.bookmarkPage("contents");c.addOutlineEntry("Contents","contents",0)
    y=chrome(c,"START HERE","Contents",2,total,version)
    y=paragraph(c,"Use this guide by task. Select a chapter below or use your PDF viewer's bookmarks. Menu paths refer to the current application; shortcut defaults can be customized.",y,gap=13)
    for idx,(num,title,_) in enumerate(chapters):
        yy=y-idx*23
        c.setFillColor(PALE if idx%2==0 else WHITE);c.roundRect(M,yy-18,WIDTH,20,3,fill=1,stroke=0)
        text_color(c,TEAL,"Helvetica-Bold",10,M+8,yy-12,num)
        text_color(c,INK,"Helvetica-Bold",11,M+36,yy-12,title)
        c.setFont("Helvetica",10);c.setFillColor(MUTED);c.drawRightString(W-M-9,yy-12,str(idx+3))
        c.linkRect("",f"chapter-{num}",(M,yy-19,W-M,yy+1),relative=0,thickness=0)
    c.showPage()
    for idx,(num,title,lines) in enumerate(chapters):
        c.bookmarkPage(f"chapter-{num}");c.addOutlineEntry(f"{num} {title}",f"chapter-{num}",0)
        y=chrome(c,f"CHAPTER {num}",title,idx+3,total,version)
        try: end=render_body(c,lines,y)
        except ValueError as exc: raise ValueError(f"Chapter {num}: {exc}") from exc
        print(f"Page {idx+3}: {title} (remaining {end-43:.0f} pt)")
        c.showPage()
    c.save()
    print(f"Wrote {total} pages: {OUTPUT}")

if __name__=="__main__":
    main()
