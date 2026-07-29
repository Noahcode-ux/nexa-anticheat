import re
import os
import docx

base_dir = r"C:\Users\noahcode\Desktop\Nexa Projects\nexa anticheat"
config_path = os.path.join(base_dir, "src", "main", "resources", "config.yml")
bbcode_path = os.path.join(base_dir, "docs", "BuildByBit_Listing_BBCode.txt")
docx_path = os.path.join(base_dir, "docs", "NexaAC_Server_Owner_Config_Guide.docx")

def parse_config(path):
    configs = {}
    current_key = []
    # Read config line by line to extract keys and comments
    with open(path, "r", encoding="utf-8") as f:
        lines = f.readlines()
        
    last_comment = ""
    for line in lines:
        line_strip = line.strip()
        if not line_strip:
            continue
        if line_strip.startswith("#"):
            last_comment = line_strip.lstrip("# ").strip()
            continue
            
        # Match keys and nested levels
        match = re.match(r"^(\s*)([\w-]+)\s*:", line)
        if match:
            indent = len(match.group(1))
            key_name = match.group(2)
            level = indent // 2
            
            # Adjust current key path hierarchy
            while len(current_key) > level:
                current_key.pop()
            
            if len(current_key) == level:
                current_key.append(key_name)
            else:
                current_key[level] = key_name
                
            full_key = ".".join(current_key)
            
            # If line has a value after colon, store it
            val_match = re.match(r"^[^:]+:\s*([^\n#]+)", line_strip)
            if val_match:
                val = val_match.group(1).strip().strip('"\'')
                configs[full_key] = {"value": val, "description": last_comment}
                last_comment = ""
    return configs

def update_docx(configs):
    if not os.path.exists(docx_path):
        return
    doc = docx.Document(docx_path)
    
    # Iterate through all tables in docx
    for table in doc.tables:
        for row in table.rows:
            if len(row.cells) >= 2:
                key_cell = row.cells[0].text.strip()
                # If cell matches a config key, update the value/description cell
                if key_cell in configs:
                    val_cell = row.cells[1]
                    val_cell.text = f"Default: {configs[key_cell]['value']}. {configs[key_cell]['description']}"
                    
    doc.save(docx_path)
    print("Updated Word Doc guide successfully!")

def update_bbcode(configs):
    if not os.path.exists(bbcode_path):
        return
    with open(bbcode_path, "r", encoding="utf-8") as f:
        content = f.read()
        
    # Replace individual code configurations if listed as keys
    for key, info in configs.items():
        pattern = rf"(\[CODE\]{re.escape(key)}\[\/CODE\]\s*-\s*)([^\n]+)"
        content = re.sub(pattern, rf"\g<1>{info['description']} (Default: {info['value']})", content)
        
    with open(bbcode_path, "w", encoding="utf-8") as f:
        f.write(content)
    print("Updated BBCode listing successfully!")

if __name__ == "__main__":
    if os.path.exists(config_path):
        config_data = parse_config(config_path)
        update_docx(config_data)
        update_bbcode(config_data)
    else:
        print("config.yml not found!")
