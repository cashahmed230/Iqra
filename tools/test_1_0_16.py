"""اختبارات 1.0.16: ليفل يدوي منفصل، منزلق، كاش تالف (محاكاة منطق)."""
import sys
sys.path.insert(0, str(__import__("pathlib").Path.home()/"workspace/iqra/backend"))
# level_of منسوخة منطقيًا من app.py لتجنب اتصال قاعدة عند الاستيراد
def level_of(total, per=10000, bonus=0):
    return max(0, total//per + bonus), total % per
assert level_of(0) == (0,0)
assert level_of(25000) == (2,5000)
assert level_of(25000, bonus=1) == (3,5000)   # تزويد ليفل بلا جواهر
assert level_of(25000, bonus=-1) == (1,5000)  # ترجيع ليفل
assert level_of(0, bonus=-1) == (0,0)         # لا تحت الصفر
# جواهر أدمن: الرصيد يزيد وtotal لا يتغير فالليفل ثابت
gems, total = 100, 9000
gems += 50000
assert level_of(total)[0] == 0
# منزلق: رصيد أقل من أقل سحب يتحرك من صفر للكل بمضاعفات 5000
per=5000; balance=12000; maxw=(balance//per)*per
assert maxw==10000
for v in [0, 2600, 7400, 10000]:
    snapped=((v+per//2)//per)*per
    assert snapped % per == 0 and 0 <= snapped <= maxw
# كاش تالف: أنواع غلط ترجع افتراضي
def safe(v, typ, default):
    return v if isinstance(v, typ) else default
assert safe("نص", bool, False) is False
assert safe(123, str, "dark") == "dark"
assert safe(None, str, "emerald") == "emerald"
print("test_1_0_16: OK")
